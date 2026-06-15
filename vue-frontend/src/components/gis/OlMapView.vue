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
import Polygon from 'ol/geom/Polygon'
import { fromLonLat } from 'ol/proj'
import { Style, Stroke, Circle, Fill, Text } from 'ol/style'
import type BaseLayer from 'ol/layer/Base'
import type { DeviceResponse } from '@/types/device'
import type { BalanceSingleResult } from '@/types/dma'
import type { BurstSimulateResponse } from '@/types/emergency'
import { DEFAULT_MAP_CENTER, DEFAULT_MAP_ZOOM, resolveDeviceCoordinate, resolveZoneCenter } from '@/utils/geo'
import 'ol/ol.css'

const props = defineProps<{
  devices: DeviceResponse[]
  balanceRecords?: BalanceSingleResult[]
  mode: 'map' | 'heatmap'
  /** 应急推演结果：渲染停水范围、爆管管段与损坏设备 */
  emergencyResult?: BurstSimulateResponse | null
}>()

const mapRef = ref<HTMLDivElement | null>(null)
let map: Map | null = null
let deviceLayer: VectorLayer<VectorSource> | null = null
let pipeLayer: VectorLayer<VectorSource> | null = null
let heatmapLayer: Heatmap | null = null
let emergencyPipeLayer: VectorLayer<VectorSource> | null = null
let outageZoneLayer: VectorLayer<VectorSource> | null = null

/** 解析拓扑节点坐标（水源用分区中心，设备节点用设备坐标） */
function resolveNodeCoordinate(zoneId: number, nodeId: string): [number, number] {
  if (nodeId.toUpperCase().startsWith('SRC-')) {
    return resolveZoneCenter(zoneId)
  }
  return resolveDeviceCoordinate(zoneId, nodeId)
}

function deviceColor(type: number): string {
  const colors: Record<number, string> = {
    1: '#1677ff',
    2: '#722ed1',
    3: '#fa8c16',
    4: '#52c41a',
  }
  return colors[type] ?? '#8c8c8c'
}

function affectedStatus(deviceId: string): string | undefined {
  return props.emergencyResult?.affectedDevices.find((d) => d.deviceId === deviceId)?.status
}

function buildDeviceLayer(devices: DeviceResponse[]): VectorLayer<VectorSource> {
  const features = devices.map((d) => {
    const coord = resolveDeviceCoordinate(d.zoneId, d.deviceId)
    const aff = affectedStatus(d.deviceId)
    let fillColor = d.deviceStatus ? deviceColor(d.deviceType) : '#bfbfbf'
    let radius = 7
    if (aff === 'DAMAGED') {
      fillColor = '#ff4d4f'
      radius = 10
    } else if (aff === 'OUTAGE') {
      fillColor = '#fa8c16'
      radius = 9
    }
    const feature = new Feature({
      geometry: new Point(fromLonLat(coord)),
      device: d,
    })
    feature.setStyle(
      new Style({
        image: new Circle({
          radius,
          fill: new Fill({ color: fillColor }),
          stroke: new Stroke({
            color: aff ? '#a8071a' : '#fff',
            width: aff ? 3 : 2,
          }),
        }),
        text: new Text({
          text: aff === 'DAMAGED' ? '损' : d.deviceTypeName?.charAt(0) ?? '设',
          font: aff ? 'bold 11px sans-serif' : '10px sans-serif',
          fill: new Fill({ color: '#fff' }),
        }),
      }),
    )
    return feature
  })

  return new VectorLayer({
    source: new VectorSource({ features }),
    zIndex: 5,
  })
}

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

/** OpenLayers 漏损热力渐变：低漏损→高漏损 */
const LEAK_HEAT_GRADIENT = [
  'rgba(0, 0, 255, 0)',
  'rgba(0, 191, 255, 0.6)',
  'rgba(0, 255, 128, 0.75)',
  'rgba(255, 255, 0, 0.9)',
  'rgba(255, 69, 0, 1)',
  'rgba(255, 0, 0, 1)',
]

/** 按当前分区产销差率动态归一化热力权重，突出高漏损分区差异 */
function resolveHeatWeights(records: BalanceSingleResult[]): globalThis.Map<number, number> {
  const rates = records
    .map((r) => r.balanceRate)
    .filter((v): v is number => v != null && !Number.isNaN(v))

  const min = rates.length ? Math.min(...rates) : 0
  const max = rates.length ? Math.max(...rates) : 1
  const span = max - min

  const weights = new globalThis.Map<number, number>()
  records.forEach((r) => {
    let weight = 0.12
    if (r.balanceRate != null) {
      weight = span > 0.5 ? (r.balanceRate - min) / span : r.isOverLimit ? 1 : 0.45
      if (r.isOverLimit) {
        weight = Math.min(1, weight + 0.2)
      }
    } else if (r.isOverLimit) {
      weight = 0.9
    }
    weights.set(r.zoneId, Math.max(0.08, Math.min(1, weight)))
  })
  return weights
}

function buildHeatmapLayer(records: BalanceSingleResult[]): Heatmap {
  const weights = resolveHeatWeights(records)
  const features = records.map((r) => {
    const coord = resolveZoneCenter(r.zoneId)
    const feature = new Feature({
      geometry: new Point(fromLonLat(coord)),
    })
    feature.set('weight', weights.get(r.zoneId) ?? 0.12)
    feature.set('zoneName', r.zoneName)
    feature.set('balanceRate', r.balanceRate)
    return feature
  })

  return new Heatmap({
    source: new VectorSource({ features }),
    blur: 32,
    radius: 28,
    weight: (feature) => feature.get('weight') ?? 0.1,
    gradient: LEAK_HEAT_GRADIENT,
    zIndex: 3,
  })
}

/** 应急推演：爆管 / 停水 / 关阀管段着色 */
function buildEmergencyPipeLayer(result: BurstSimulateResponse): VectorLayer<VectorSource> {
  const features = result.affectedSegments.map((seg) => {
    const from = resolveNodeCoordinate(seg.zoneId, seg.fromNode)
    const to = resolveNodeCoordinate(seg.zoneId, seg.toNode)
    let color = '#fa8c16'
    let width = 4
    let dash: number[] | undefined = [8, 4]
    if (seg.status === 'BURST') {
      color = '#ff4d4f'
      width = 6
      dash = undefined
    } else if (seg.status === 'ISOLATED') {
      color = '#8c8c8c'
      width = 3
    }
    return new Feature({
      geometry: new LineString([fromLonLat(from), fromLonLat(to)]),
      segment: seg,
      style: new Style({
        stroke: new Stroke({ color, width, lineDash: dash }),
      }),
    })
  })

  return new VectorLayer({
    source: new VectorSource({ features }),
    style: (feature) => feature.get('style') as Style,
    zIndex: 4,
  })
}

/** 停水范围多边形（由停水节点坐标外扩生成） */
function buildOutageZoneLayer(result: BurstSimulateResponse): VectorLayer<VectorSource> {
  const features: Feature[] = []
  const pad = 0.0012

  result.outageScopes.forEach((scope) => {
    const coords = scope.outageNodeIds
      .map((nodeId) => resolveNodeCoordinate(scope.zoneId, nodeId))
      .filter((c) => c[0] != null)
    if (coords.length < 2) {
      return
    }
    const lngs = coords.map((c) => c[0])
    const lats = coords.map((c) => c[1])
    const minLng = Math.min(...lngs) - pad
    const maxLng = Math.max(...lngs) + pad
    const minLat = Math.min(...lats) - pad
    const maxLat = Math.max(...lats) + pad
    const ring = [
      [minLng, minLat],
      [maxLng, minLat],
      [maxLng, maxLat],
      [minLng, maxLat],
      [minLng, minLat],
    ].map((c) => fromLonLat(c as [number, number]))

    features.push(
      new Feature({
        geometry: new Polygon([ring]),
        zone: scope,
      }),
    )
  })

  return new VectorLayer({
    source: new VectorSource({ features }),
    style: new Style({
      fill: new Fill({ color: 'rgba(255, 77, 79, 0.18)' }),
      stroke: new Stroke({ color: '#ff4d4f', width: 2, lineDash: [4, 4] }),
    }),
    zIndex: 2,
  })
}

function removeEmergencyLayers() {
  if (!map) return
  if (emergencyPipeLayer) {
    map.removeLayer(emergencyPipeLayer)
    emergencyPipeLayer = null
  }
  if (outageZoneLayer) {
    map.removeLayer(outageZoneLayer)
    outageZoneLayer = null
  }
}

function applyEmergencyLayers() {
  if (!map) return
  removeEmergencyLayers()
  if (!props.emergencyResult) return
  outageZoneLayer = buildOutageZoneLayer(props.emergencyResult)
  emergencyPipeLayer = buildEmergencyPipeLayer(props.emergencyResult)
  map.addLayer(outageZoneLayer)
  map.addLayer(emergencyPipeLayer)
}

function initMap() {
  if (!mapRef.value || map) return

  const layers: BaseLayer[] = [new TileLayer({ source: new OSM() })]

  if (props.mode !== 'heatmap') {
    deviceLayer = buildDeviceLayer(props.devices)
    pipeLayer = buildPipeLayer(props.devices)
    layers.push(pipeLayer, deviceLayer)
  }

  if (props.mode === 'heatmap' && props.balanceRecords?.length) {
    heatmapLayer = buildHeatmapLayer(props.balanceRecords)
    layers.push(heatmapLayer)
  }

  map = new Map({
    target: mapRef.value,
    layers,
    view: new View({
      center: fromLonLat(DEFAULT_MAP_CENTER),
      zoom: DEFAULT_MAP_ZOOM,
    }),
  })
  applyEmergencyLayers()
}

function refreshLayers() {
  if (!map) return

  if (deviceLayer) map.removeLayer(deviceLayer)
  if (pipeLayer) map.removeLayer(pipeLayer)
  if (heatmapLayer) map.removeLayer(heatmapLayer)
  deviceLayer = null
  pipeLayer = null
  heatmapLayer = null

  if (props.mode !== 'heatmap') {
    deviceLayer = buildDeviceLayer(props.devices)
    pipeLayer = buildPipeLayer(props.devices)
    map.addLayer(pipeLayer)
    map.addLayer(deviceLayer)
  }

  if (props.mode === 'heatmap' && props.balanceRecords?.length) {
    heatmapLayer = buildHeatmapLayer(props.balanceRecords)
    map.addLayer(heatmapLayer)
  }

  applyEmergencyLayers()
}

onMounted(initMap)
onUnmounted(() => {
  map?.setTarget(undefined)
  map = null
})

watch(
  () => [props.devices, props.balanceRecords, props.mode, props.emergencyResult],
  refreshLayers,
  { deep: true },
)
</script>

<template>
  <div ref="mapRef" class="ol-map" />
</template>
