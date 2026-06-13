<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { fetchLoginLogs } from '@/api/loginLog'
import type { LoginLogResponse } from '@/api/loginLog'

/** 登录日志审计（管理员） */
const loading = ref(false)
const logs = ref<LoginLogResponse[]>([])

async function loadData() {
  loading.value = true
  try {
    logs.value = await fetchLoginLogs(100)
  } finally {
    loading.value = false
  }
}

onMounted(loadData)
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>登录日志</h2>
      <el-button @click="loadData">刷新</el-button>
    </div>

    <div class="page-card">
      <el-table v-loading="loading" :data="logs" border>
        <el-table-column prop="logId" label="ID" width="80" />
        <el-table-column prop="userName" label="用户名" width="120" />
        <el-table-column prop="loginIp" label="登录IP" width="140" />
        <el-table-column prop="loginTime" label="登录时间" width="180" />
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'" size="small">
              {{ row.success ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failReason" label="失败原因" min-width="200" show-overflow-tooltip />
      </el-table>
    </div>
  </div>
</template>
