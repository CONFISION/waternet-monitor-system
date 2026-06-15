import type { BalanceSingleResult } from '@/types/dma'
import type { DeviceReading } from '@/types/zmq'

export interface GisPipeSegment {
  pipeId: string
  zoneId: number
  fromNode: string
  toNode: string
  diameterMm?: number
  fromLng: number
  fromLat: number
  toLng: number
  toLat: number
  avgFlow: number | null
  avgPress: number | null
}

export interface LeakPoint {
  leakId: string
  zoneId: number
  zoneName: string
  lng: number
  lat: number
  errorRadiusM: number
  confidence: number
  peakNoiseDb: number | null
  pipeSegment: string
  evidence: string
  locatedAt: string
}

export interface GisOverviewResponse {
  pipeSegments: GisPipeSegment[]
  deviceReadings: DeviceReading[]
  leakPoints: LeakPoint[]
  balanceRecords: BalanceSingleResult[]
}

export interface GisLayerOptions {
  showPressure: boolean
  showFlow: boolean
  showHeatmap: boolean
  showLeakPoints: boolean
  showEmergency: boolean
}
