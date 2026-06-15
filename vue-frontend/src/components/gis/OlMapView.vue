<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted, watch } from 'vue'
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
import type { GisLayerOptions, GisPipeSegment, LeakPoint } from '@/types/gis'
import type { DeviceReading } from '@/types/zmq'
import { DEFAULT_MAP_CENTER, DEFAULT_MAP_ZOOM, resolveDeviceCoordinate, resolveZoneCenter } from '@/utils/geo'
import 'ol/ol.css'

const props = defineProps<{
  devices: DeviceResponse[]
  pipeSegments?: GisPipeSegment[]
  leakPoints?: LeakPoint[]
  balanceRecords?: BalanceSingleResult[]
  telemetry?: DeviceReading[]
  layers?: GisLayerOptions
  /** 兼容漏损统计页仅热力图模式 */
  mode?: 'map' | 'heatmap'
  emergencyResult?: BurstSimulateResponse | null
}>()

const effectiveLayers = computed<GisLayerOptions>(() => {
  if (props.layers) return props.layers
  if (props.mode === 'heatmap') {
    return { showPressure: false, showFlow: false, showHeatmap: true, showLeakPoints: false, showEmergency: false }
  }
  return {
    showPressure: true,
    showFlow: true,
    showHeatmap: false,
    showLeakPoints: true,
    showEmergency: !!props.emergencyResult,
  }
})

const telemetryMap = computed(() => {
  const map = new globalThis.Map<string, DeviceReading>()
  for (const r of props.telemetry ?? []) {
    map.set(r.deviceId, r)
  }
  return map
})

const mapRef = ref<HTMLDivElement | null>(null)
let map: Map | null = null
let pipeLayer: VectorLayer<VectorSource> | null = null
let deviceLayer: VectorLayer<VectorSource> | null = null
let heatmapLayer: Heatmap | null = null
let leakLayer: VectorLayer<VectorSource> | null = null
let emergencyPipeLayer: VectorLayer<VectorSource> | null = null
let outageZoneLayer: VectorLayer<VectorSource> | null = null

const LEAK_HEAT_GRADIENT = [
  'rgba(0, 0, 255, 0)',
  'rgba(0, 191, 255, 0.6)',
  'rgba(0, 255, 128, 0.75)',
  'rgba(255, 255, 0, 0.9)',
  'rgba(255, 69, 0, 1)',
  'rgba(255, 0, 0, 1)',
]

function resolveNodeCoordinate(zoneId: number, nodeId: string): [number, number] {
  if (nodeId.toUpperCase().startsWith('SRC-')) return resolveZoneCenter(zoneId)
  return resolveDeviceCoordinate(zoneId, nodeId)
}

function pressureColor(press: number | null | undefined): string {
  const v = press ?? 0
  const t = Math.min(1, Math.max(0, v / 1.6))
  if (t < 0.33) return '#313695'
  if (t < 0.66) return '#fdae61'
  return '#d73027'
}

function flowWidth(flow: number | null | undefined): number {
  const v = flow ?? 0
  return Math.min(8, Math.max(2, 2 + v / 50))
}

function deviceColor(type: number): string {
  const colors: Record<number, string> = { 1: '#1677ff', 2: '#722ed1', 3: '#fa8c16', 4: '#52c41a' }
  return colors[type] ?? '#8c8c8c'
}

function affectedStatus(deviceId: string): string | undefined {
  return props.emergencyResult?.affectedDevices.find((d) => d.deviceId === deviceId)?.status
}

function resolveHeatWeights(records: BalanceSingleResult[]): globalThis.Map<number, number> {
  const rates = records.map((r) => r.balanceRate).filter((v): v is number => v != null && !Number.isNaN(v))
  const min = rates.length ? Math.min(...rates) : 0
  const max = rates.length ? Math.max(...rates) : 1
  const span = max - min
  const weights = new globalThis.Map<number, number>()
  records.forEach((r) => {
    let weight = 0.12
    if (r.balanceRate != null) {
      weight = span > 0.5 ? (r.balanceRate - min) / span : r.isOverLimit ? 1 : 0.45
      if (r.isOverLimit) weight = Math.min(1, weight + 0.2)
    } else if (r.isOverLimit) {
      weight = 0.9
    }
    weights.set(r.zoneId, Math.max(0.08, Math.min(1, weight)))
  })
  return weights
}

function errorCirclePolygon(lng: number, lat: number, radiusM: number): Polygon {
  const ring: number[][] = []
  for (let i = 0; i <= 64; i++) {
    const angle = (i / 64) * Math.PI * 2
    const dx = radiusM * Math.cos(angle)
    const dy = radiusM * Math.sin(angle)
    const dLng = dx / (111320 * Math.cos((lat * Math.PI) / 180))
    const dLat = dy / 111320
    ring.push(fromLonLat([lng + dLng, lat + dLat]) as unknown as number[])
  }
  return new Polygon([ring as unknown as number[][]])
}

function buildPipeLayer(): VectorLayer<VectorSource> {
  const segments = props.pipeSegments ?? []
  const features: Feature[] = []

  if (segments.length > 0) {
    for (const seg of segments) {
      const color = effectiveLayers.value.showPressure
        ? pressureColor(seg.avgPress)
        : '#69b1ff'
      const width = effectiveLayers.value.showFlow ? flowWidth(seg.avgFlow) : 3
      features.push(
        new Feature({
          geometry: new LineString([
            fromLonLat([seg.fromLng, seg.fromLat]),
            fromLonLat([seg.toLng, seg.toLat]),
          ]),
          style: new Style({
            stroke: new Stroke({
              color,
              width,
              lineCap: 'round',
            }),
          }),
        }),
      )
    }
  } else {
    const zoneIds = [...new Set(props.devices.map((d) => d.zoneId))]
    zoneIds.forEach((zoneId) => {
      const center = resolveZoneCenter(zoneId)
      props.devices
        .filter((d) => d.zoneId === zoneId)
        .forEach((d) => {
          const end = resolveDeviceCoordinate(d.zoneId, d.deviceId)
          const reading = telemetryMap.value.get(d.deviceId)
          features.push(
            new Feature({
              geometry: new LineString([fromLonLat(center), fromLonLat(end)]),
              style: new Style({
                stroke: new Stroke({
                  color: effectiveLayers.value.showPressure
                    ? pressureColor(reading?.avgPress)
                    : '#69b1ff',
                  width: effectiveLayers.value.showFlow
                    ? flowWidth(reading?.avgFlow)
                    : 2,
                  lineDash: [6, 4],
                }),
              }),
            }),
          )
        })
    })
  }

  return new VectorLayer({
    source: new VectorSource({ features }),
    style: (f) => f.get('style') as Style,
    zIndex: 2,
  })
}

function buildDeviceLayer(): VectorLayer<VectorSource> {
  const features = props.devices.map((d) => {
    const coord = resolveDeviceCoordinate(d.zoneId, d.deviceId)
    const aff = affectedStatus(d.deviceId)
    const reading = telemetryMap.value.get(d.deviceId)
    let fillColor = d.deviceStatus ? deviceColor(d.deviceType) : '#bfbfbf'
    let radius = 7
    if (aff === 'DAMAGED') {
      fillColor = '#ff4d4f'
      radius = 10
    } else if (aff === 'OUTAGE') {
      fillColor = '#fa8c16'
      radius = 9
    }
    const strokeColor = effectiveLayers.value.showPressure
      ? pressureColor(reading?.avgPress)
      : aff ? '#a8071a' : '#fff'

    const label = aff === 'DAMAGED'
      ? '损'
      : effectiveLayers.value.showPressure && reading?.avgPress != null
        ? reading.avgPress.toFixed(2)
        : d.deviceTypeName?.charAt(0) ?? '设'

    return new Feature({
      geometry: new Point(fromLonLat(coord)),
      device: d,
      style: new Style({
        image: new Circle({
          radius,
          fill: new Fill({ color: fillColor }),
          stroke: new Stroke({ color: strokeColor, width: aff || effectiveLayers.value.showPressure ? 3 : 2 }),
        }),
        text: new Text({
          text: label,
          font: aff ? 'bold 10px sans-serif' : '9px sans-serif',
          fill: new Fill({ color: '#fff' }),
        }),
      }),
    })
  })

  return new VectorLayer({
    source: new VectorSource({ features }),
    style: (f) => f.get('style') as Style,
    zIndex: 5,
  })
}

function buildHeatmapLayer(records: BalanceSingleResult[]): Heatmap {
  const weights = resolveHeatWeights(records)
  const features = records.map((r) => {
    const coord = resolveZoneCenter(r.zoneId)
    const feature = new Feature({ geometry: new Point(fromLonLat(coord)) })
    feature.set('weight', weights.get(r.zoneId) ?? 0.12)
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

function buildLeakLayer(points: LeakPoint[]): VectorLayer<VectorSource> {
  const features: Feature[] = []
  for (const p of points) {
    features.push(
      new Feature({
        geometry: errorCirclePolygon(p.lng, p.lat, p.errorRadiusM),
        style: new Style({
          fill: new Fill({ color: 'rgba(255, 77, 79, 0.15)' }),
          stroke: new Stroke({ color: '#ff4d4f', width: 2, lineDash: [4, 4] }),
        }),
      }),
    )
    features.push(
      new Feature({
        geometry: new Point(fromLonLat([p.lng, p.lat])),
        leak: p,
        style: new Style({
          image: new Circle({
            radius: 8,
            fill: new Fill({ color: '#ff4d4f' }),
            stroke: new Stroke({ color: '#fff', width: 2 }),
          }),
          text: new Text({
            text: '漏',
            font: 'bold 11px sans-serif',
            fill: new Fill({ color: '#fff' }),
            offsetY: 1,
          }),
        }),
      }),
    )
  }
  return new VectorLayer({
    source: new VectorSource({ features }),
    style: (f) => f.get('style') as Style,
    zIndex: 6,
  })
}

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
      style: new Style({ stroke: new Stroke({ color, width, lineDash: dash }) }),
    })
  })
  return new VectorLayer({
    source: new VectorSource({ features }),
    style: (f) => f.get('style') as Style,
    zIndex: 7,
  })
}

function buildOutageZoneLayer(result: BurstSimulateResponse): VectorLayer<VectorSource> {
  const features: Feature[] = []
  const pad = 0.0012
  result.outageScopes.forEach((scope) => {
    const coords = scope.outageNodeIds
      .map((nodeId) => resolveNodeCoordinate(scope.zoneId, nodeId))
      .filter((c) => c[0] != null)
    if (coords.length < 2) return
    const lngs = coords.map((c) => c[0])
    const lats = coords.map((c) => c[1])
    const ring = [
      [Math.min(...lngs) - pad, Math.min(...lats) - pad],
      [Math.max(...lngs) + pad, Math.min(...lats) - pad],
      [Math.max(...lngs) + pad, Math.max(...lats) + pad],
      [Math.min(...lngs) - pad, Math.max(...lats) + pad],
      [Math.min(...lngs) - pad, Math.min(...lats) - pad],
    ].map((c) => fromLonLat(c as [number, number]))
    features.push(new Feature({ geometry: new Polygon([ring]) }))
  })
  return new VectorLayer({
    source: new VectorSource({ features }),
    style: new Style({
      fill: new Fill({ color: 'rgba(255, 77, 79, 0.18)' }),
      stroke: new Stroke({ color: '#ff4d4f', width: 2, lineDash: [4, 4] }),
    }),
    zIndex: 4,
  })
}

function removeLayer(layer: BaseLayer | null) {
  if (map && layer) map.removeLayer(layer)
}

function applyEmergencyLayers() {
  removeLayer(emergencyPipeLayer)
  removeLayer(outageZoneLayer)
  emergencyPipeLayer = null
  outageZoneLayer = null
  if (!effectiveLayers.value.showEmergency || !props.emergencyResult) return
  outageZoneLayer = buildOutageZoneLayer(props.emergencyResult)
  emergencyPipeLayer = buildEmergencyPipeLayer(props.emergencyResult)
  map?.addLayer(outageZoneLayer)
  map?.addLayer(emergencyPipeLayer)
}

function refreshLayers() {
  if (!map) return
  removeLayer(pipeLayer)
  removeLayer(deviceLayer)
  removeLayer(heatmapLayer)
  removeLayer(leakLayer)
  pipeLayer = null
  deviceLayer = null
  heatmapLayer = null
  leakLayer = null

  const layers = effectiveLayers.value
  if (layers.showPressure || layers.showFlow || props.mode !== 'heatmap') {
    pipeLayer = buildPipeLayer()
    map.addLayer(pipeLayer)
  }
  if (props.mode !== 'heatmap') {
    deviceLayer = buildDeviceLayer()
    map.addLayer(deviceLayer)
  }
  if (layers.showHeatmap && props.balanceRecords?.length) {
    heatmapLayer = buildHeatmapLayer(props.balanceRecords)
    map.addLayer(heatmapLayer)
  }
  if (layers.showLeakPoints && props.leakPoints?.length) {
    leakLayer = buildLeakLayer(props.leakPoints)
    map.addLayer(leakLayer)
  }
  applyEmergencyLayers()
}

function initMap() {
  if (!mapRef.value || map) return
  map = new Map({
    target: mapRef.value,
    layers: [new TileLayer({ source: new OSM() })],
    view: new View({ center: fromLonLat(DEFAULT_MAP_CENTER), zoom: DEFAULT_MAP_ZOOM }),
  })
  refreshLayers()
}

onMounted(initMap)
onUnmounted(() => {
  map?.setTarget(undefined)
  map = null
})

watch(
  () => [
    props.devices,
    props.pipeSegments,
    props.leakPoints,
    props.balanceRecords,
    props.telemetry,
    props.emergencyResult,
    props.layers,
    props.mode,
  ],
  refreshLayers,
  { deep: true },
)
</script>

<template>
  <div ref="mapRef" class="ol-map" />
</template>

<style scoped>
.ol-map {
  width: 100%;
  height: 100%;
}
</style>
