import { http, request } from '@/utils/request'
import type { PageResult } from '@/types/api'
import type {
  RepairOrderAssignRequest,
  RepairOrderPageQuery,
  RepairOrderResponse,
  RepairOrderStatisticsResponse,
  RepairOrderStatusUpdateRequest,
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

/** 指派抢修处理人 */
export function assignOrder(orderId: string, data: RepairOrderAssignRequest) {
  return request<RepairOrderResponse>(http.put(`/api/order/${orderId}/assign`, data))
}

/** 更新工单状态（如标记完成） */
export function updateOrderStatus(orderId: string, data: RepairOrderStatusUpdateRequest) {
  return request<RepairOrderResponse>(http.put(`/api/order/${orderId}/status`, data))
}
