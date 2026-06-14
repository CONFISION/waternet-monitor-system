/** ZeroMQ 实时看板相关类型 */

export interface DashboardSnapshotResponse {
  deviceReadings: DeviceReading[]
  recentAlarms: AlarmEvent[]
}

export interface DeviceReading {
  deviceId: string
  deviceName?: string | null
  zoneId: number
  deviceType: number
  avgFlow: number | null
  avgPress: number | null
  noiseFreq?: number | null
  noiseDb?: number | null
  dataSource?: number | null
  isAbnormal: boolean
  abnormalType: string | null
  collectTime: string
  receivedAt: string
}

export interface AlarmEvent {
  eventType: string
  msgId: string
  deviceId: string
  zoneId: number
  leakLevel: number | null
  title: string
  description: string
  eventTime: string
  receivedAt: string
  orderCreated: boolean
}

export interface ZeroMqStatusResponse {
  enabled: boolean
  connected: boolean
  connectAddress: string
  subscribedTopics: string[]
  listenerThreadAlive: boolean
  lastMessageTime: string | null
  messageCountByTopic: Record<string, number>
  lastError: string | null
  startedAt: string
}
