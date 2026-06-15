<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import OlMapView from '@/components/gis/OlMapView.vue'
import { fetchBalanceAll } from '@/api/dma'
import { fetchDeviceList } from '@/api/device'
import type { BalanceAllResult } from '@/types/dma'
import type { DeviceResponse } from '@/types/device'

/** 漏损统计分析：产销差一览表 + 实时漏损热力图 */
const loading = ref(false)
const period = ref<'DAY' | 'WEEK' | 'MONTH'>('DAY')
const result = ref<BalanceAllResult | null>(null)
const devices = ref<DeviceResponse[]>([])
let refreshTimer: ReturnType<typeof setInterval> | null = null

async function loadData() {
  loading.value = true
  try {
    const [balance, deviceList] = await Promise.all([
      fetchBalanceAll(period.value),
      devices.value.length ? Promise.resolve(devices.value) : fetchDeviceList(),
    ])
    result.value = balance
    if (!devices.value.length) {
      devices.value = deviceList
    }
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadData()
  refreshTimer = setInterval(loadData, 30_000)
})

onUnmounted(() => {
  if (refreshTimer) clearInterval(refreshTimer)
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>漏损统计分析</h2>
      <el-radio-group v-model="period" @change="loadData">
        <el-radio-button value="DAY">日</el-radio-button>
        <el-radio-button value="WEEK">周</el-radio-button>
        <el-radio-button value="MONTH">月</el-radio-button>
      </el-radio-group>
    </div>

    <div v-loading="loading" class="page-card heatmap-card">
      <div class="section-header">
        <h3>漏损实时热力图</h3>
        <span class="hint">热力强度按各分区产销差率相对高低着色 · 每 30 秒刷新</span>
      </div>
      <div class="heatmap-legend">
        <span>低漏损</span>
        <span class="gradient-bar" />
        <span>高漏损</span>
        <el-tag type="danger" size="small">
          超标 {{ result?.overLimitCount ?? 0 }} 个分区
        </el-tag>
      </div>
      <div class="map-container">
        <OlMapView
          v-if="result?.records?.length"
          :devices="devices"
          :balance-records="result.records"
          mode="heatmap"
        />
        <el-empty v-else description="暂无产销差数据" />
      </div>
    </div>

    <div v-loading="loading" class="page-card">
      <div class="summary" v-if="result">
        <el-alert
          :title="`共 ${result.totalZones} 个分区，${result.overLimitCount} 个损耗超标`"
          :type="result.overLimitCount > 0 ? 'warning' : 'success'"
          show-icon
          :closable="false"
        />
      </div>

      <el-table :data="result?.records ?? []" border style="margin-top: 16px">
        <el-table-column prop="zoneName" label="DMA分区" width="140" />
        <el-table-column prop="totalInflow" label="进水量(m³)" width="120" />
        <el-table-column prop="totalTerminal" label="售水量(m³)" width="120" />
        <el-table-column prop="balanceAmount" label="产销差(m³)" width="120" />
        <el-table-column label="产销差率(%)" width="120">
          <template #default="{ row }">
            {{ row.balanceRate != null ? row.balanceRate.toFixed(2) : '-' }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.isOverLimit ? 'danger' : 'success'" size="small">
              {{ row.statusLabel }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="startTime" label="统计起始" min-width="170" />
        <el-table-column prop="endTime" label="统计结束" min-width="170" />
      </el-table>
    </div>
  </div>
</template>

<style scoped>
.summary {
  margin-bottom: 8px;
}

.heatmap-card {
  margin-bottom: 16px;
}

.section-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;

  h3 {
    margin: 0;
    font-size: 16px;
  }
}

.hint {
  font-size: 12px;
  color: #8c8c8c;
}

.heatmap-legend {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  font-size: 12px;
  color: #595959;
}

.gradient-bar {
  flex: 1;
  max-width: 200px;
  height: 10px;
  border-radius: 4px;
  background: linear-gradient(to right, #0000ff, #00bfff, #00ff80, #ffff00, #ff4500, #ff0000);
}

.map-container {
  height: 360px;
}
</style>
