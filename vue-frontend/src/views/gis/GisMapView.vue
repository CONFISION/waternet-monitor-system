<script setup lang="ts">
import { ref, onMounted } from 'vue'
import OlMapView from '@/components/gis/OlMapView.vue'
import { fetchDeviceList } from '@/api/device'
import { fetchBalanceAll } from '@/api/dma'
import type { DeviceResponse } from '@/types/device'
import type { BalanceSingleResult } from '@/types/dma'

/** 管网 GIS：底图渲染 + 设备点位 + 漏损热力图切换 */
const activeTab = ref<'map' | 'heatmap'>('map')
const devices = ref<DeviceResponse[]>([])
const balanceRecords = ref<BalanceSingleResult[]>([])
const loading = ref(false)

async function loadData() {
  loading.value = true
  try {
    const [deviceList, balance] = await Promise.all([
      fetchDeviceList(),
      fetchBalanceAll('DAY'),
    ])
    devices.value = deviceList
    balanceRecords.value = balance.records
  } finally {
    loading.value = false
  }
}

onMounted(loadData)
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>管网 GIS</h2>
      <el-radio-group v-model="activeTab">
        <el-radio-button value="map">底图与设备标注</el-radio-button>
        <el-radio-button value="heatmap">漏损热力图</el-radio-button>
      </el-radio-group>
    </div>

    <div v-loading="loading" class="page-card">
      <div class="legend" v-if="activeTab === 'map'">
        <el-tag type="primary">压力计</el-tag>
        <el-tag color="#722ed1" style="color:#fff;border:none">噪声仪</el-tag>
        <el-tag type="warning">阀门</el-tag>
        <el-tag type="success">流量计</el-tag>
        <span class="legend-hint">灰色=离线</span>
      </div>
      <div class="legend" v-else>
        <span>热力强度 = 产销差率（红区=高漏损风险）</span>
        <el-tag type="danger">超标 {{ balanceRecords.filter(r => r.isOverLimit).length }} 个分区</el-tag>
      </div>

      <div class="map-container">
        <OlMapView
          :devices="devices"
          :balance-records="balanceRecords"
          :mode="activeTab"
        />
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 12px;
  font-size: 13px;
}

.legend-hint {
  color: #8c8c8c;
  margin-left: 8px;
}
</style>
