/** 抢修工单相关类型 */

export interface RepairOrderResponse {
  orderId: string
  deviceId: string
  deviceType: number | null
  deviceTypeName: string | null
  zoneId: number | null
  zoneName: string | null
  leakLevel: number
  leakLevelName: string
  leakLocation: string | null
  orderStatus: number
  orderStatusName: string
  assignUserId: number | null
  assignUserName: string | null
  createTime: string
  finishTime: string | null
}

export interface RepairOrderStatisticsResponse {
  total: number
  pending: number
  inProgress: number
  completed: number
}

export interface RepairOrderPageQuery {
  page?: number
  size?: number
  deviceId?: string
  orderStatus?: number
  leakLevel?: number
}

export interface RepairOrderAssignRequest {
  assignUserId: number
}

export interface RepairOrderStatusUpdateRequest {
  orderStatus: number
}

export const ORDER_STATUSES = [
  { value: 0, label: '待处理' },
  { value: 1, label: '处理中' },
  { value: 2, label: '已完成' },
] as const

export const LEAK_LEVELS = [
  { value: 1, label: '轻微' },
  { value: 2, label: '中等' },
  { value: 3, label: '严重' },
] as const
