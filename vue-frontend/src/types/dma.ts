/** DMA 分区与漏损统计相关类型 */

export interface DmaZoneResponse {
  zoneId: number
  zoneName: string
  zoneCode: string
  adminUserId: number | null
  zoneRemark: string | null
}

export interface BalanceSingleResult {
  zoneId: number
  zoneName: string
  period: 'DAY' | 'WEEK' | 'MONTH'
  startTime: string
  endTime: string
  totalInflow: number | null
  totalTerminal: number | null
  balanceAmount: number | null
  balanceRate: number | null
  isOverLimit: boolean
  statusLabel: string
}

export interface BalanceAllResult {
  totalZones: number
  overLimitCount: number
  records: BalanceSingleResult[]
}
