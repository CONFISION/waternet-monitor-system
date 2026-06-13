/**
 * GIS 坐标工具。
 *
 * 当前数据库 pipe_device 表未存储经纬度，演示场景下根据 zoneId / deviceId
 * 生成确定性坐标，保证同一设备在地图上位置稳定，便于联调与答辩演示。
 * 默认中心点：某县城供水管网演示区域（WGS84）。
 */

/** 演示区域中心（经度, 纬度） */
const DEMO_CENTER: [number, number] = [116.397428, 39.90923]

/** 各 DMA 分区在地图上的基准偏移（度），按 zoneId 索引 */
const ZONE_OFFSETS: Record<number, [number, number]> = {
  1: [0, 0],
  2: [0.012, 0.008],
  3: [-0.01, 0.006],
  4: [0.006, -0.009],
  5: [-0.008, -0.007],
}

/**
 * 将字符串哈希为 0~1 之间的浮点数，用于在同一分区内分散设备点位。
 */
function hash01(input: string): number {
  let hash = 0
  for (let i = 0; i < input.length; i++) {
    hash = (hash << 5) - hash + input.charCodeAt(i)
    hash |= 0
  }
  return Math.abs(hash % 10000) / 10000
}

/**
 * 根据分区 ID 与设备 ID 计算演示用 WGS84 坐标 [lng, lat]。
 */
export function resolveDeviceCoordinate(zoneId: number, deviceId: string): [number, number] {
  const zoneOffset = ZONE_OFFSETS[zoneId] ?? [
    (zoneId % 5) * 0.005,
    (zoneId % 3) * 0.004,
  ]
  const h1 = hash01(deviceId)
  const h2 = hash01(deviceId.split('').reverse().join(''))
  const spread = 0.004
  return [
    DEMO_CENTER[0] + zoneOffset[0] + (h1 - 0.5) * spread,
    DEMO_CENTER[1] + zoneOffset[1] + (h2 - 0.5) * spread,
  ]
}

/**
 * 根据分区 ID 计算分区中心坐标，用于漏损热力图聚合展示。
 */
export function resolveZoneCenter(zoneId: number): [number, number] {
  const offset = ZONE_OFFSETS[zoneId] ?? [(zoneId % 5) * 0.005, (zoneId % 3) * 0.004]
  return [DEMO_CENTER[0] + offset[0], DEMO_CENTER[1] + offset[1]]
}

/** OpenLayers 默认视图范围 */
export const DEFAULT_MAP_CENTER = DEMO_CENTER
export const DEFAULT_MAP_ZOOM = 14
