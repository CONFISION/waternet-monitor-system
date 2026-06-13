/**
 * 与后端 {@link com.waternet.backend.common.ApiResponse} 对齐的统一响应体。
 */
export interface ApiResponse<T = unknown> {
  code: number
  message: string
  data: T
}

/**
 * 与后端 {@link com.waternet.backend.common.PageResult} 对齐的分页结构。
 */
export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
}

/** 业务成功码，与 ErrorCode.SUCCESS 一致 */
export const API_SUCCESS_CODE = 0
