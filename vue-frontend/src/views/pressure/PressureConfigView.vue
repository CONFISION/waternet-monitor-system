<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import {
  fetchGlobalPressure,
  fetchZonePressurePage,
  updateGlobalPressure,
  updateZonePressure,
  updateZonePressureStatus,
  resetGlobalPressure,
  resetZonePressure,
} from '@/api/pressure'
import type { GlobalPressureResponse, ZonePressureResponse } from '@/api/pressure'

/** 管网压力调度参数配置页 */
const auth = useAuthStore()
const loading = ref(false)
const globalConfig = ref<GlobalPressureResponse | null>(null)
const zoneList = ref<ZonePressureResponse[]>([])
const zoneTotal = ref(0)
const zoneQuery = reactive({ page: 1, size: 10 })

const globalForm = reactive({
  globalUpper: 0,
  globalLower: 0,
  fluctuateTol: 0,
})

async function loadGlobal() {
  globalConfig.value = await fetchGlobalPressure()
  Object.assign(globalForm, globalConfig.value)
}

async function loadZones() {
  loading.value = true
  try {
    const res = await fetchZonePressurePage(zoneQuery)
    zoneList.value = res.records
    zoneTotal.value = res.total
  } finally {
    loading.value = false
  }
}

async function saveGlobal() {
  await updateGlobalPressure({ ...globalForm })
  ElMessage.success('全局参数已保存')
  loadGlobal()
}

async function resetGlobal() {
  await ElMessageBox.confirm('确定重置全局压力参数为出厂默认值？', '提示', { type: 'warning' })
  globalConfig.value = await resetGlobalPressure()
  Object.assign(globalForm, globalConfig.value)
  ElMessage.success('已重置')
}

async function saveZone(row: ZonePressureResponse) {
  await updateZonePressure(row.zoneId, { zoneUpper: row.zoneUpper, zoneLower: row.zoneLower })
  ElMessage.success(`${row.zoneName} 参数已保存`)
}

async function toggleZoneStatus(row: ZonePressureResponse) {
  await updateZonePressureStatus(row.zoneId, !row.zoneStatus)
  ElMessage.success('状态已切换')
  loadZones()
}

async function resetZone(row: ZonePressureResponse) {
  await ElMessageBox.confirm(`确定重置分区 ${row.zoneName} 的参数？`, '提示', { type: 'warning' })
  await resetZonePressure(row.zoneId)
  ElMessage.success('已重置')
  loadZones()
}

onMounted(async () => {
  await loadGlobal()
  await loadZones()
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>压力调度配置</h2>
    </div>

    <div class="page-card" style="margin-bottom: 16px">
      <div class="page-header">
        <h2>全局压力参数</h2>
        <div v-if="auth.hasPerm('btn:pressure:reset')">
          <el-button @click="resetGlobal">重置默认</el-button>
        </div>
      </div>
      <el-form :inline="true" label-width="140px">
        <el-form-item label="压力上限(MPa)">
          <el-input-number v-model="globalForm.globalUpper" :min="0" :max="1.6" :step="0.01" :disabled="!auth.hasPerm('btn:pressure:config-edit')" />
        </el-form-item>
        <el-form-item label="压力下限(MPa)">
          <el-input-number v-model="globalForm.globalLower" :min="0" :max="1.6" :step="0.01" :disabled="!auth.hasPerm('btn:pressure:config-edit')" />
        </el-form-item>
        <el-form-item label="波动容忍(MPa)">
          <el-input-number v-model="globalForm.fluctuateTol" :min="0" :max="0.5" :step="0.01" :disabled="!auth.hasPerm('btn:pressure:config-edit')" />
        </el-form-item>
        <el-form-item v-if="auth.hasPerm('btn:pressure:config-edit')">
          <el-button type="primary" @click="saveGlobal">保存全局参数</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="page-card">
      <div class="page-header"><h2>分区压力参数</h2></div>
      <el-table v-loading="loading" :data="zoneList" border>
        <el-table-column prop="zoneName" label="DMA分区" width="140" />
        <el-table-column label="上限(MPa)" width="160">
          <template #default="{ row }">
            <el-input-number v-model="row.zoneUpper" :min="0" :max="1.6" :step="0.01" size="small" :disabled="!auth.hasPerm('btn:pressure:config-edit')" />
          </template>
        </el-table-column>
        <el-table-column label="下限(MPa)" width="160">
          <template #default="{ row }">
            <el-input-number v-model="row.zoneLower" :min="0" :max="1.6" :step="0.01" size="small" :disabled="!auth.hasPerm('btn:pressure:config-edit')" />
          </template>
        </el-table-column>
        <el-table-column label="启用" width="90">
          <template #default="{ row }">
            <el-switch
              :model-value="row.zoneStatus"
              :disabled="!auth.hasPerm('api:pressure:status-update')"
              @change="toggleZoneStatus(row)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180">
          <template #default="{ row }">
            <el-button v-if="auth.hasPerm('btn:pressure:config-edit')" link type="primary" @click="saveZone(row)">保存</el-button>
            <el-button v-if="auth.hasPerm('btn:pressure:reset')" link @click="resetZone(row)">重置</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="zoneQuery.page"
        v-model:page-size="zoneQuery.size"
        class="pagination"
        layout="total, prev, pager, next"
        :total="zoneTotal"
        @current-change="loadZones"
      />
    </div>
  </div>
</template>

<style scoped>
.pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
