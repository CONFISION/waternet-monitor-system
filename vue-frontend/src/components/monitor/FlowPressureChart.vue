<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted } from 'vue'
import * as echarts from 'echarts'
import type { DeviceReading } from '@/types/zmq'

const props = defineProps<{
  readings: DeviceReading[]
}>()

const chartRef = ref<HTMLDivElement | null>(null)
let chart: echarts.ECharts | null = null

function render() {
  if (!chartRef.value) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
  }

  const labels = props.readings.map((r) => r.deviceId.slice(0, 8))
  chart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['流量(m³/h)', '压力(MPa)'] },
    grid: { left: 48, right: 48, bottom: 32, top: 40 },
    xAxis: { type: 'category', data: labels, axisLabel: { rotate: 30 } },
    yAxis: [
      { type: 'value', name: '流量', min: 0 },
      { type: 'value', name: '压力', min: 0, max: 1.6 },
    ],
    series: [
      {
        name: '流量(m³/h)',
        type: 'bar',
        data: props.readings.map((r) => r.avgFlow ?? 0),
        itemStyle: { color: '#1677ff' },
      },
      {
        name: '压力(MPa)',
        type: 'line',
        yAxisIndex: 1,
        data: props.readings.map((r) => r.avgPress ?? 0),
        itemStyle: { color: '#52c41a' },
        smooth: true,
      },
    ],
  })
}

function handleResize() {
  chart?.resize()
}

onMounted(() => {
  render()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})

watch(() => props.readings, render, { deep: true })
</script>

<template>
  <div ref="chartRef" class="flow-chart" />
</template>

<style scoped>
.flow-chart {
  width: 100%;
  height: 320px;
}
</style>
