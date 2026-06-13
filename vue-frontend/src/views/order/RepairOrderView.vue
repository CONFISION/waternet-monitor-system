<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import StatCard from '@/components/common/StatCard.vue'
import { fetchOrderPage, fetchOrderDetail, fetchOrderStatistics } from '@/api/order'
import type { RepairOrderResponse } from '@/types/order'
import { ORDER_STATUSES, LEAK_LEVELS } from '@/types/order'

/** 抢修工单管理：分页查询 + 详情抽屉 + 统计概览 */
const loading = ref(false)
const tableData = ref<RepairOrderResponse[]>([])
const total = ref(0)
const stats = ref({ total: 0, pending: 0, inProgress: 0, completed: 0 })
const detailVisible = ref(false)
const detail = ref<RepairOrderResponse | null>(null)

const query = reactive({
  page: 1,
  size: 10,
  deviceId: '',
  orderStatus: undefined as number | undefined,
  leakLevel: undefined as number | undefined,
})

async function loadStats() {
  stats.value = await fetchOrderStatistics()
}

async function loadData() {
  loading.value = true
  try {
    const res = await fetchOrderPage({ ...query })
    tableData.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function showDetail(orderId: string) {
  detail.value = await fetchOrderDetail(orderId)
  detailVisible.value = true
}

function statusTagType(status: number) {
  if (status === 0) return 'warning'
  if (status === 1) return 'primary'
  return 'success'
}

function leakTagType(level: number) {
  if (level >= 3) return 'danger'
  if (level === 2) return 'warning'
  return 'info'
}

onMounted(async () => {
  await loadStats()
  await loadData()
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>抢修工单</h2>
    </div>

    <div class="stat-grid">
      <StatCard title="工单总数" :value="stats.total" />
      <StatCard title="待处理" :value="stats.pending" color="#fa8c16" />
      <StatCard title="处理中" :value="stats.inProgress" color="#1677ff" />
      <StatCard title="已完成" :value="stats.completed" color="#52c41a" />
    </div>

    <div class="page-card">
      <div class="toolbar">
        <el-input v-model="query.deviceId" placeholder="设备ID" clearable style="width: 260px" @keyup.enter="loadData" />
        <el-select v-model="query.orderStatus" placeholder="工单状态" clearable style="width: 120px" @change="loadData">
          <el-option v-for="s in ORDER_STATUSES" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
        <el-select v-model="query.leakLevel" placeholder="漏损等级" clearable style="width: 120px" @change="loadData">
          <el-option v-for="l in LEAK_LEVELS" :key="l.value" :label="l.label" :value="l.value" />
        </el-select>
        <el-button type="primary" @click="loadData">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="tableData" border>
        <el-table-column prop="orderId" label="工单ID" min-width="280" show-overflow-tooltip />
        <el-table-column prop="deviceId" label="设备ID" min-width="260" show-overflow-tooltip />
        <el-table-column prop="zoneName" label="DMA分区" width="120" />
        <el-table-column label="漏损等级" width="100">
          <template #default="{ row }">
            <el-tag :type="leakTagType(row.leakLevel)" size="small">{{ row.leakLevelName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.orderStatus)" size="small">{{ row.orderStatusName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row.orderId)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        class="pagination"
        layout="total, prev, pager, next"
        :total="total"
        @current-change="loadData"
      />
    </div>

    <el-drawer v-model="detailVisible" title="工单详情" size="420px">
      <template v-if="detail">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="工单ID">{{ detail.orderId }}</el-descriptions-item>
          <el-descriptions-item label="设备ID">{{ detail.deviceId }}</el-descriptions-item>
          <el-descriptions-item label="设备类型">{{ detail.deviceTypeName ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="DMA分区">{{ detail.zoneName ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="漏损等级">{{ detail.leakLevelName }}</el-descriptions-item>
          <el-descriptions-item label="漏损位置">{{ detail.leakLocation ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="工单状态">{{ detail.orderStatusName }}</el-descriptions-item>
          <el-descriptions-item label="指派人员">{{ detail.assignUserId ?? '未指派' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ detail.createTime }}</el-descriptions-item>
          <el-descriptions-item label="完成时间">{{ detail.finishTime ?? '-' }}</el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
