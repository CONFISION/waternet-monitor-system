<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { fetchBalanceAll } from '@/api/dma'
import type { BalanceAllResult } from '@/types/dma'

/** 漏损统计分析：全分区产销差一览表 */
const loading = ref(false)
const period = ref<'DAY' | 'WEEK' | 'MONTH'>('DAY')
const result = ref<BalanceAllResult | null>(null)

async function loadData() {
  loading.value = true
  try {
    result.value = await fetchBalanceAll(period.value)
  } finally {
    loading.value = false
  }
}

onMounted(loadData)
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
</style>
