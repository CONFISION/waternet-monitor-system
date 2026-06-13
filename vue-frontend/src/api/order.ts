import { http, request } from '@/utils/request'
import type { PageResult } from '@/types/api'
import type {
  RepairOrderPageQuery,
  RepairOrderResponse,
  RepairOrderStatisticsResponse,
} from '@/types/order'

/** 工单分页查询 */
export function fetchOrderPage(params: RepairOrderPageQuery) {
  return request<PageResult<RepairOrderResponse>>(http.get('/api/order/page', { params }))
}

/** 工单详情 */
export function fetchOrderDetail(orderId: string) {
  return request<RepairOrderResponse>(http.get(`/api/order/${orderId}`))
}

/** 工单数量统计 */
export function fetchOrderStatistics() {
  return request<RepairOrderStatisticsResponse>(http.get('/api/order/statistics'))
}

/** 按设备查询关联工单 */
export function fetchOrdersByDevice(deviceId: string) {
  return request<RepairOrderResponse[]>(http.get(`/api/order/device/${deviceId}`))
}
