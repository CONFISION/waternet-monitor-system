<script setup lang="ts">
import { ref, reactive, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StatCard from '@/components/common/StatCard.vue'
import { useAuthStore } from '@/stores/auth'
import { fetchUserList } from '@/api/user'
import {
  fetchOrderPage,
  fetchOrderDetail,
  fetchOrderStatistics,
  assignOrder,
  updateOrderStatus,
} from '@/api/order'
import type { RepairOrderResponse } from '@/types/order'
import { ORDER_STATUSES, LEAK_LEVELS } from '@/types/order'
import type { UserInfoResponse } from '@/types/auth'

/** 抢修工单管理：分页查询 + 详情抽屉 + 指派/完成 */
const auth = useAuthStore()
const loading = ref(false)
const actionLoading = ref(false)
const tableData = ref<RepairOrderResponse[]>([])
const total = ref(0)
const stats = ref({ total: 0, pending: 0, inProgress: 0, completed: 0 })
const detailVisible = ref(false)
const detail = ref<RepairOrderResponse | null>(null)

const assignDialogVisible = ref(false)
const assignTarget = ref<RepairOrderResponse | null>(null)
const userOptions = ref<UserInfoResponse[]>([])
const assignForm = reactive({ assignUserId: undefined as number | undefined })

const canAssign = computed(() => auth.hasPerm('api:order:assign'))
const canComplete = computed(() => auth.hasPerm('api:order:update-status'))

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

async function refreshAll() {
  await Promise.all([loadStats(), loadData()])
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

function canAssignRow(row: RepairOrderResponse) {
  return canAssign.value && row.orderStatus === 0
}

function canCompleteRow(row: RepairOrderResponse) {
  return canComplete.value && row.orderStatus === 1
}

async function openAssign(row: RepairOrderResponse) {
  assignTarget.value = row
  assignForm.assignUserId = row.assignUserId ?? undefined
  if (userOptions.value.length === 0) {
    const users = await fetchUserList()
    userOptions.value = users.filter((u) => u.userStatus)
  }
  assignDialogVisible.value = true
}

async function submitAssign() {
  if (!assignTarget.value || assignForm.assignUserId == null) {
    ElMessage.warning('请选择指派人员')
    return
  }
  actionLoading.value = true
  try {
    const updated = await assignOrder(assignTarget.value.orderId, {
      assignUserId: assignForm.assignUserId,
    })
    ElMessage.success('指派成功')
    assignDialogVisible.value = false
    if (detail.value?.orderId === updated.orderId) {
      detail.value = updated
    }
    await refreshAll()
  } finally {
    actionLoading.value = false
  }
}

async function completeOrder(row: RepairOrderResponse) {
  await ElMessageBox.confirm(
    `确认将工单标记为已完成？\n设备：${row.deviceId}`,
    '完成工单',
    { type: 'warning', confirmButtonText: '确认完成', cancelButtonText: '取消' },
  )
  actionLoading.value = true
  try {
    const updated = await updateOrderStatus(row.orderId, { orderStatus: 2 })
    ElMessage.success('工单已完成')
    if (detail.value?.orderId === updated.orderId) {
      detail.value = updated
    }
    await refreshAll()
  } finally {
    actionLoading.value = false
  }
}

onMounted(async () => {
  await refreshAll()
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
        <el-table-column label="指派人员" width="110" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.assignUserName ?? (row.assignUserId != null ? `用户#${row.assignUserId}` : '未指派') }}
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" :width="canAssign || canComplete ? 180 : 90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row.orderId)">详情</el-button>
            <el-button
              v-if="canAssignRow(row)"
              link
              type="warning"
              :disabled="actionLoading"
              @click="openAssign(row)"
            >
              指派
            </el-button>
            <el-button
              v-if="canCompleteRow(row)"
              link
              type="success"
              :disabled="actionLoading"
              @click="completeOrder(row)"
            >
              完成
            </el-button>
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
          <el-descriptions-item label="指派人员">
            {{ detail.assignUserName ?? (detail.assignUserId != null ? `用户#${detail.assignUserId}` : '未指派') }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ detail.createTime }}</el-descriptions-item>
          <el-descriptions-item label="完成时间">{{ detail.finishTime ?? '-' }}</el-descriptions-item>
        </el-descriptions>

        <div v-if="canAssignRow(detail) || canCompleteRow(detail)" class="drawer-actions">
          <el-button
            v-if="canAssignRow(detail)"
            type="warning"
            :loading="actionLoading"
            @click="openAssign(detail)"
          >
            指派处理人
          </el-button>
          <el-button
            v-if="canCompleteRow(detail)"
            type="success"
            :loading="actionLoading"
            @click="completeOrder(detail)"
          >
            标记完成
          </el-button>
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="assignDialogVisible" title="指派处理人" width="400px" destroy-on-close>
      <el-form label-width="88px">
        <el-form-item label="工单设备">
          <span>{{ assignTarget?.deviceId }}</span>
        </el-form-item>
        <el-form-item label="处理人" required>
          <el-select
            v-model="assignForm.assignUserId"
            placeholder="选择处理人"
            filterable
            style="width: 100%"
          >
            <el-option
              v-for="u in userOptions"
              :key="u.userId"
              :label="`${u.username}（${u.roleName}）`"
              :value="u.userId"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="assignDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="actionLoading" @click="submitAssign">确认指派</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.pagination {
  margin-top: 16px;
  justify-content: flex-end;
}

.drawer-actions {
  display: flex;
  gap: 12px;
  margin-top: 20px;
}
</style>
