<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import StatCard from '@/components/common/StatCard.vue'
import FlowPressureChart from '@/components/monitor/FlowPressureChart.vue'
import { useDashboardWs } from '@/composables/useDashboardWs'
import { fetchDeviceStatistics } from '@/api/device'
import { fetchOrderStatistics } from '@/api/order'
import { fetchZmqStatus } from '@/api/zmq'
import type { ZeroMqStatusResponse } from '@/types/zmq'

/** 系统首页：汇总 KPI + 实时流量压力看板 + 最近预警 */
const deviceStats = ref({ total: 0, online: 0, offline: 0 })
const orderStats = ref({ total: 0, pending: 0, inProgress: 0, completed: 0 })
const zmqConnected = ref(false)

const { snapshot, connected, usePolling } = useDashboardWs()

let zmqPollTimer: ReturnType<typeof setInterval> | null = null

function resolveZmqConnected(status: ZeroMqStatusResponse | null): boolean {
  if (!status?.enabled) return false
  if (status.connected) return true
  return status.listenerThreadAlive
}

async function refreshZmqStatus() {
  try {
    const status = await fetchZmqStatus()
    zmqConnected.value = resolveZmqConnected(status)
  } catch {
    zmqConnected.value = false
  }
}

onMounted(async () => {
  const [device, order] = await Promise.allSettled([
    fetchDeviceStatistics(),
    fetchOrderStatistics(),
  ])
  if (device.status === 'fulfilled') deviceStats.value = device.value
  if (order.status === 'fulfilled') orderStats.value = order.value
  await refreshZmqStatus()
  zmqPollTimer = setInterval(refreshZmqStatus, 10_000)
})

onUnmounted(() => {
  if (zmqPollTimer) clearInterval(zmqPollTimer)
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>系统首页</h2>
      <el-tag :type="connected ? 'success' : 'info'" size="small">
        {{ connected ? 'WebSocket 已连接' : usePolling ? 'HTTP 轮询模式' : '连接中...' }}
      </el-tag>
    </div>

    <div class="stat-grid">
      <StatCard title="设备总数" :value="deviceStats.total" color="#1677ff" />
      <StatCard title="在线设备" :value="deviceStats.online" color="#52c41a" />
      <StatCard title="离线设备" :value="deviceStats.offline" color="#8c8c8c" />
      <StatCard title="待处理工单" :value="orderStats.pending" color="#fa8c16" />
      <StatCard title="ZeroMQ" :value="zmqConnected ? '已连接' : '未连接'" :color="zmqConnected ? '#52c41a' : '#ff4d4f'" />
    </div>

    <el-row :gutter="16">
      <el-col :span="14">
        <div class="page-card">
          <div class="page-header">
            <h2>实时流量压力看板</h2>
          </div>
          <FlowPressureChart
            v-if="snapshot?.deviceReadings?.length"
            :readings="snapshot.deviceReadings"
          />
          <el-empty v-else description="暂无时序数据，请启动 IoT 模拟器并等待采集" />
        </div>
      </el-col>
      <el-col :span="10">
        <div class="page-card alarm-panel">
          <div class="page-header">
            <h2>最近预警</h2>
          </div>
          <el-timeline v-if="snapshot?.recentAlarms?.length">
            <el-timeline-item
              v-for="alarm in snapshot.recentAlarms"
              :key="alarm.msgId"
              :timestamp="alarm.eventTime"
              :type="alarm.leakLevel && alarm.leakLevel >= 3 ? 'danger' : 'warning'"
            >
              <p class="alarm-row">
                <span class="alarm-label">漏损设备</span>
                <span class="alarm-value">{{ alarm.deviceName || alarm.deviceId }}</span>
              </p>
              <p class="alarm-row">
                <span class="alarm-label">位置</span>
                <span class="alarm-value">{{ alarm.leakLocation || '未知位置' }}</span>
              </p>
              <p class="alarm-row">
                <span class="alarm-label">报警理由</span>
                <span class="alarm-value">{{ alarm.alarmReason || alarm.description }}</span>
              </p>
              <el-tag v-if="alarm.orderCreated" size="small" type="success">已生成工单</el-tag>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-else description="暂无预警事件" />
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped lang="scss">
.alarm-panel {
  min-height: 380px;
}

.alarm-row {
  margin: 0 0 4px;
  font-size: 13px;
  line-height: 1.5;
}

.alarm-label {
  display: inline-block;
  width: 64px;
  color: #8c8c8c;
}

.alarm-value {
  color: #262626;
  font-weight: 500;
}
</style>
