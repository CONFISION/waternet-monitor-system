<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import {
  fetchDevicePage,
  createDevice,
  updateDevice,
  deleteDevice,
  batchDeleteDevices,
  updateDeviceStatus,
  checkMqttClientid,
} from '@/api/device'
import { fetchDmaZoneList } from '@/api/dma'
import type { DeviceResponse } from '@/types/device'
import type { DmaZoneResponse } from '@/types/dma'
import { DEVICE_TYPES, DEVICE_USES } from '@/types/device'

/** 管网资产设备台账：分页 CRUD + 状态管理 */
const auth = useAuthStore()
const loading = ref(false)
const tableData = ref<DeviceResponse[]>([])
const total = ref(0)
const zones = ref<DmaZoneResponse[]>([])
const selectedIds = ref<string[]>([])

const query = reactive({
  page: 1,
  size: 10,
  zoneId: undefined as number | undefined,
  deviceType: undefined as number | undefined,
  deviceStatus: undefined as boolean | undefined,
  mqttClientid: '',
})

const dialogVisible = ref(false)
const dialogTitle = ref('新增设备')
const editingId = ref<string | null>(null)
const form = reactive({
  deviceType: 1,
  zoneId: undefined as number | undefined,
  deviceName: '',
  mqttClientid: '',
  deviceUse: 0,
})

async function loadZones() {
  zones.value = await fetchDmaZoneList()
}

async function loadData() {
  loading.value = true
  try {
    const res = await fetchDevicePage({ ...query })
    tableData.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  dialogTitle.value = '新增设备'
  editingId.value = null
  Object.assign(form, { deviceType: 1, zoneId: zones.value[0]?.zoneId, deviceName: '', mqttClientid: '', deviceUse: 0 })
  dialogVisible.value = true
}

function openEdit(row: DeviceResponse) {
  dialogTitle.value = '编辑设备'
  editingId.value = row.deviceId
  Object.assign(form, {
    deviceType: row.deviceType,
    zoneId: row.zoneId,
    deviceName: row.deviceName ?? '',
    mqttClientid: row.mqttClientid,
    deviceUse: row.deviceUse,
  })
  dialogVisible.value = true
}

async function handleSubmit() {
  if (!form.zoneId || !form.deviceName.trim() || !form.mqttClientid) {
    ElMessage.warning('请填写完整信息')
    return
  }
  const check = await checkMqttClientid(form.mqttClientid, editingId.value ?? undefined)
  if (!check.available) {
    ElMessage.error('MQTT 标识已被占用')
    return
  }
  if (editingId.value) {
    await updateDevice(editingId.value, { ...form })
    ElMessage.success('更新成功')
  } else {
    await createDevice({ ...form, zoneId: form.zoneId })
    ElMessage.success('创建成功')
  }
  dialogVisible.value = false
  loadData()
}

async function handleDelete(row: DeviceResponse) {
  await ElMessageBox.confirm(`确定删除设备「${row.deviceName || row.deviceId}」？`, '提示', { type: 'warning' })
  await deleteDevice(row.deviceId)
  ElMessage.success('已删除')
  loadData()
}

async function handleBatchDelete() {
  if (!selectedIds.value.length) return
  await ElMessageBox.confirm(`确定批量删除 ${selectedIds.value.length} 台设备？`, '提示', { type: 'warning' })
  await batchDeleteDevices(selectedIds.value)
  ElMessage.success('批量删除成功')
  selectedIds.value = []
  loadData()
}

async function toggleStatus(row: DeviceResponse) {
  await updateDeviceStatus(row.deviceId, !row.deviceStatus)
  ElMessage.success('状态已更新')
  loadData()
}

function handleSelectionChange(rows: DeviceResponse[]) {
  selectedIds.value = rows.map((r) => r.deviceId)
}

onMounted(async () => {
  await loadZones()
  await loadData()
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>设备台账</h2>
      <div>
        <el-button
          v-if="auth.hasPerm('btn:device:delete')"
          type="danger"
          :disabled="!selectedIds.length"
          @click="handleBatchDelete"
        >
          批量删除
        </el-button>
        <el-button v-if="auth.hasPerm('btn:device:create')" type="primary" @click="openCreate">
          新增设备
        </el-button>
      </div>
    </div>

    <div class="page-card">
      <div class="toolbar">
        <el-select v-model="query.zoneId" placeholder="DMA分区" clearable style="width: 160px" @change="loadData">
          <el-option v-for="z in zones" :key="z.zoneId" :label="z.zoneName" :value="z.zoneId" />
        </el-select>
        <el-select v-model="query.deviceType" placeholder="设备类型" clearable style="width: 140px" @change="loadData">
          <el-option v-for="t in DEVICE_TYPES" :key="t.value" :label="t.label" :value="t.value" />
        </el-select>
        <el-select v-model="query.deviceStatus" placeholder="在线状态" clearable style="width: 120px" @change="loadData">
          <el-option label="在线" :value="true" />
          <el-option label="离线" :value="false" />
        </el-select>
        <el-input v-model="query.mqttClientid" placeholder="MQTT标识" clearable style="width: 180px" @clear="loadData" @keyup.enter="loadData" />
        <el-button type="primary" @click="loadData">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="tableData" border @selection-change="handleSelectionChange">
        <el-table-column type="selection" width="48" />
        <el-table-column prop="deviceName" label="设备名称" width="140" show-overflow-tooltip />
        <el-table-column prop="deviceId" label="设备ID" width="120" show-overflow-tooltip />
        <el-table-column prop="deviceTypeName" label="类型" width="110" />
        <el-table-column prop="zoneName" label="DMA分区" width="120" />
        <el-table-column prop="mqttClientid" label="MQTT标识" min-width="160" show-overflow-tooltip />
        <el-table-column prop="deviceUseName" label="用途" width="130" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.deviceStatus ? 'success' : 'info'" size="small">
              {{ row.deviceStatus ? '在线' : '离线' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="auth.hasPerm('btn:device:edit')" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="auth.hasPerm('api:device:update-status')" link @click="toggleStatus(row)">
              {{ row.deviceStatus ? '置离线' : '置在线' }}
            </el-button>
            <el-button v-if="auth.hasPerm('btn:device:delete')" link type="danger" @click="handleDelete(row)">删除</el-button>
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

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="480px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="设备类型" required>
          <el-select v-model="form.deviceType" style="width: 100%">
            <el-option v-for="t in DEVICE_TYPES" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="DMA分区" required>
          <el-select v-model="form.zoneId" style="width: 100%">
            <el-option v-for="z in zones" :key="z.zoneId" :label="z.zoneName" :value="z.zoneId" />
          </el-select>
        </el-form-item>
        <el-form-item label="设备名称" required>
          <el-input v-model="form.deviceName" maxlength="48" placeholder="如：东城-进水表" />
        </el-form-item>
        <el-form-item label="MQTT标识" required>
          <el-input v-model="form.mqttClientid" maxlength="64" />
        </el-form-item>
        <el-form-item label="设备用途">
          <el-select v-model="form.deviceUse" style="width: 100%">
            <el-option v-for="u in DEVICE_USES" :key="u.value" :label="u.label" :value="u.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
