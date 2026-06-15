/** ZeroMQ 实时看板相关类型 */

/** 数据来源：1=MQTT 2=Modbus TCP 3=C++ 仿真聚合 */
export const DATA_SOURCE = {
  MQTT: 1,
  MODBUS: 2,
  CPP_AGG: 3,
} as const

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
  deviceName?: string | null
  zoneId: number
  leakLevel: number | null
  leakLocation?: string | null
  alarmReason?: string | null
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
