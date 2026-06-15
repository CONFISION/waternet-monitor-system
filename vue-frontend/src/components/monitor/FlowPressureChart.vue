<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted, computed } from 'vue'
import * as echarts from 'echarts'
import type { DeviceReading } from '@/types/zmq'
import { DATA_SOURCE } from '@/types/zmq'
import type { IotTimeseriesPoint } from '@/types/iot'
import { fetchIotTimeseries, fetchIotChartDevices } from '@/api/iot'

const props = defineProps<{
  readings: DeviceReading[]
}>()

const chartRef = ref<HTMLDivElement | null>(null)
let chart: echarts.ECharts | null = null
let refreshTimer: ReturnType<typeof setInterval> | null = null

const selectedDeviceId = ref('')
const chartDevices = ref<Array<{ deviceId: string; deviceName: string; zoneName?: string }>>([])
const points = ref<IotTimeseriesPoint[]>([])
const loading = ref(false)

/** 可选设备：优先 API 列表，WebSocket 快照兜底 */
const deviceOptions = computed(() => {
  if (chartDevices.value.length > 0) {
    return chartDevices.value.map((d) => ({
      value: d.deviceId,
      label: d.zoneName ? `${d.deviceName}（${d.zoneName}）` : d.deviceName,
    }))
  }
  return props.readings
    .filter((r) => isIotLiveReading(r) && (r.avgFlow != null || r.avgPress != null))
    .map((r) => ({
      value: r.deviceId,
      label: r.deviceName ?? r.deviceId,
    }))
})

const selectedLabel = computed(
  () => deviceOptions.value.find((o) => o.value === selectedDeviceId.value)?.label ?? '',
)

function isIotLiveReading(live: DeviceReading) {
  return live.dataSource === DATA_SOURCE.MQTT || live.dataSource === DATA_SOURCE.MODBUS
}

function mergeLivePoint(live: DeviceReading | undefined) {
  if (!live || !selectedDeviceId.value || !isIotLiveReading(live)) return
  const time = live.collectTime ?? live.receivedAt
  if (!time) return

  const last = points.value[points.value.length - 1]
  if (last?.collectTime === time) {
    points.value = [
      ...points.value.slice(0, -1),
      {
        collectTime: time,
        flowValue: live.avgFlow,
        pressValue: live.avgPress,
      },
    ]
  } else {
    const next = [
      ...points.value,
      { collectTime: time, flowValue: live.avgFlow, pressValue: live.avgPress },
    ]
    points.value = next.length > 120 ? next.slice(-120) : next
  }
  renderChart()
}

async function loadChartDevices() {
  try {
    chartDevices.value = await fetchIotChartDevices()
    if (!selectedDeviceId.value && chartDevices.value.length > 0) {
      selectedDeviceId.value = chartDevices.value[0].deviceId
    }
  } catch {
    // 权限不足或无数据时由 readings 兜底
  }
}

async function loadTimeseries() {
  if (!selectedDeviceId.value) return
  loading.value = true
  try {
    const res = await fetchIotTimeseries(selectedDeviceId.value, 10)
    points.value = res.points ?? []
    mergeLivePoint(props.readings.find((r) => r.deviceId === selectedDeviceId.value))
    renderChart()
  } finally {
    loading.value = false
  }
}

function renderChart() {
  if (!chartRef.value) return
  if (!chart) chart = echarts.init(chartRef.value)

  const times = points.value.map((p) => p.collectTime)
  const flows = points.value.map((p) => p.flowValue)
  const presses = points.value.map((p) => p.pressValue)

  chart.setOption({
    title: {
      text: selectedLabel.value || '请选择设备',
      left: 'center',
      textStyle: { fontSize: 14, fontWeight: 500 },
    },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'cross' },
    },
    legend: { data: ['流量(m³/h)', '压力(MPa)'], top: 28 },
    grid: { left: 56, right: 56, bottom: 48, top: 72 },
    xAxis: {
      type: 'category',
      data: times,
      boundaryGap: false,
      axisLabel: {
        rotate: 35,
        formatter: (v: string) => (v.length >= 16 ? v.slice(11, 19) : v),
      },
    },
    yAxis: [
      { type: 'value', name: '流量', min: 0, max: 500, splitLine: { show: true } },
      { type: 'value', name: '压力', min: 0, max: 1.6, splitLine: { show: false } },
    ],
    series: [
      {
        name: '流量(m³/h)',
        type: 'line',
        smooth: true,
        showSymbol: times.length <= 24,
        data: flows,
        itemStyle: { color: '#1677ff' },
        areaStyle: { color: 'rgba(22,119,255,0.08)' },
      },
      {
        name: '压力(MPa)',
        type: 'line',
        smooth: true,
        yAxisIndex: 1,
        showSymbol: times.length <= 24,
        data: presses,
        itemStyle: { color: '#52c41a' },
      },
    ],
  })
}

function handleResize() {
  chart?.resize()
}

watch(selectedDeviceId, () => {
  loadTimeseries()
})

watch(
  () => props.readings,
  (readings) => {
    mergeLivePoint(readings.find((r) => r.deviceId === selectedDeviceId.value))
    if (!selectedDeviceId.value && deviceOptions.value.length > 0) {
      selectedDeviceId.value = deviceOptions.value[0].value
    }
  },
  { deep: true },
)

onMounted(async () => {
  await loadChartDevices()
  if (!selectedDeviceId.value && deviceOptions.value.length > 0) {
    selectedDeviceId.value = deviceOptions.value[0].value
  } else {
    await loadTimeseries()
  }
  refreshTimer = setInterval(loadTimeseries, 10_000)
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  if (refreshTimer) clearInterval(refreshTimer)
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div class="chart-panel">
    <div class="chart-toolbar">
      <el-select
        v-model="selectedDeviceId"
        placeholder="选择监测设备"
        filterable
        style="width: 280px"
      >
        <el-option
          v-for="opt in deviceOptions"
          :key="opt.value"
          :label="opt.label"
          :value="opt.value"
        />
      </el-select>
      <span class="hint">近 10 分钟时序 · 每 10 秒自动刷新 · WebSocket 实时追加点</span>
    </div>
    <div v-loading="loading" ref="chartRef" class="flow-chart" />
    <el-empty v-if="!loading && points.length === 0 && selectedDeviceId" description="暂无时序数据，请启动 IoT 模拟器" />
  </div>
</template>

<style scoped>
.chart-panel {
  position: relative;
}

.chart-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.hint {
  font-size: 12px;
  color: #8c8c8c;
}

.flow-chart {
  width: 100%;
  height: 360px;
}
</style>
