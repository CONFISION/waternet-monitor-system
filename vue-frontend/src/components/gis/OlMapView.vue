<script setup lang="ts">
import { ref, onMounted, onUnmounted, watch } from 'vue'
import Map from 'ol/Map'
import View from 'ol/View'
import TileLayer from 'ol/layer/Tile'
import VectorLayer from 'ol/layer/Vector'
import Heatmap from 'ol/layer/Heatmap'
import OSM from 'ol/source/OSM'
import VectorSource from 'ol/source/Vector'
import Feature from 'ol/Feature'
import Point from 'ol/geom/Point'
import LineString from 'ol/geom/LineString'
import { fromLonLat } from 'ol/proj'
import { Style, Stroke, Circle, Fill, Text } from 'ol/style'
import type BaseLayer from 'ol/layer/Base'
import type { DeviceResponse } from '@/types/device'
import type { BalanceSingleResult } from '@/types/dma'
import { DEFAULT_MAP_CENTER, DEFAULT_MAP_ZOOM, resolveDeviceCoordinate, resolveZoneCenter } from '@/utils/geo'
import 'ol/ol.css'

const props = defineProps<{
  /** 设备列表，用于底图点位标注 */
  devices: DeviceResponse[]
  /** 产销差数据，用于漏损热力图（mode=heatmap 时生效） */
  balanceRecords?: BalanceSingleResult[]
  /** map=底图标注  heatmap=漏损热力图 */
  mode: 'map' | 'heatmap'
}>()

const mapRef = ref<HTMLDivElement | null>(null)
let map: Map | null = null
let deviceLayer: VectorLayer<VectorSource> | null = null
let pipeLayer: VectorLayer<VectorSource> | null = null
let heatmapLayer: Heatmap | null = null

/** 根据设备类型返回标注颜色 */
function deviceColor(type: number): string {
  const colors: Record<number, string> = {
    1: '#1677ff',
    2: '#722ed1',
    3: '#fa8c16',
    4: '#52c41a',
  }
  return colors[type] ?? '#8c8c8c'
}

/** 创建设备矢量图层 */
function buildDeviceLayer(devices: DeviceResponse[]): VectorLayer<VectorSource> {
  const features = devices.map((d) => {
    const coord = resolveDeviceCoordinate(d.zoneId, d.deviceId)
    const feature = new Feature({
      geometry: new Point(fromLonLat(coord)),
      device: d,
    })
    feature.setStyle(
      new Style({
        image: new Circle({
          radius: 7,
          fill: new Fill({ color: d.deviceStatus ? deviceColor(d.deviceType) : '#bfbfbf' }),
          stroke: new Stroke({ color: '#fff', width: 2 }),
        }),
        text: new Text({
          text: d.deviceTypeName?.charAt(0) ?? '设',
          font: '10px sans-serif',
          fill: new Fill({ color: '#fff' }),
        }),
      }),
    )
    return feature
  })

  return new VectorLayer({
    source: new VectorSource({ features }),
    zIndex: 3,
  })
}

/** 演示用管网线段：按分区中心生成放射状管线 */
function buildPipeLayer(devices: DeviceResponse[]): VectorLayer<VectorSource> {
  const zoneIds = [...new Set(devices.map((d) => d.zoneId))]
  const features: Feature[] = []

  zoneIds.forEach((zoneId) => {
    const center = resolveZoneCenter(zoneId)
    const zoneDevices = devices.filter((d) => d.zoneId === zoneId)
    zoneDevices.forEach((d) => {
      const end = resolveDeviceCoordinate(d.zoneId, d.deviceId)
      features.push(
        new Feature({
          geometry: new LineString([fromLonLat(center), fromLonLat(end)]),
        }),
      )
    })
  })

  return new VectorLayer({
    source: new VectorSource({ features }),
    style: new Style({
      stroke: new Stroke({ color: '#69b1ff', width: 2, lineDash: [6, 4] }),
    }),
    zIndex: 1,
  })
}

/** 漏损热力图层：权重 = 产销差率（无数据时给最小权重） */
function buildHeatmapLayer(records: BalanceSingleResult[]): Heatmap {
  const features = records.map((r) => {
    const coord = resolveZoneCenter(r.zoneId)
    const weight = r.balanceRate != null ? Math.min(r.balanceRate / 30, 1) : 0.1
    const feature = new Feature({
      geometry: new Point(fromLonLat(coord)),
      weight,
    })
    return feature
  })

  return new Heatmap({
    source: new VectorSource({ features }),
    blur: 28,
    radius: 22,
    zIndex: 2,
  })
}

function initMap() {
  if (!mapRef.value || map) return

  deviceLayer = buildDeviceLayer(props.devices)
  pipeLayer = buildPipeLayer(props.devices)

  const layers: BaseLayer[] = [
    new TileLayer({ source: new OSM() }),
    pipeLayer,
    deviceLayer,
  ]

  if (props.mode === 'heatmap' && props.balanceRecords?.length) {
    heatmapLayer = buildHeatmapLayer(props.balanceRecords)
    layers.splice(2, 0, heatmapLayer)
  }

  map = new Map({
    target: mapRef.value,
    layers,
    view: new View({
      center: fromLonLat(DEFAULT_MAP_CENTER),
      zoom: DEFAULT_MAP_ZOOM,
    }),
  })
}

function refreshLayers() {
  if (!map) return

  if (deviceLayer) map.removeLayer(deviceLayer)
  if (pipeLayer) map.removeLayer(pipeLayer)
  if (heatmapLayer) map.removeLayer(heatmapLayer)

  deviceLayer = buildDeviceLayer(props.devices)
  pipeLayer = buildPipeLayer(props.devices)
  map.addLayer(pipeLayer)
  map.addLayer(deviceLayer)

  if (props.mode === 'heatmap' && props.balanceRecords?.length) {
    heatmapLayer = buildHeatmapLayer(props.balanceRecords)
    map.addLayer(heatmapLayer)
  }
}

onMounted(initMap)
onUnmounted(() => {
  map?.setTarget(undefined)
  map = null
})

watch(() => [props.devices, props.balanceRecords, props.mode], refreshLayers, { deep: true })
</script>

<template>
  <div ref="mapRef" class="ol-map" />
</template>
