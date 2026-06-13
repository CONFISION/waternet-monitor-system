<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import {
  fetchUserList,
  createUser,
  updateUser,
  deleteUser,
  resetUserPassword,
  assignUserRole,
} from '@/api/user'
import { fetchRoleList } from '@/api/role'
import type { UserInfoResponse } from '@/types/auth'
import type { RoleResponse } from '@/api/role'

/** 用户管理（管理员） */
const auth = useAuthStore()
const loading = ref(false)
const users = ref<UserInfoResponse[]>([])
const roles = ref<RoleResponse[]>([])
const dialogVisible = ref(false)
const form = ref({ username: '', password: '', phone: '', roleId: 0 })

async function loadData() {
  loading.value = true
  try {
    users.value = await fetchUserList()
  } finally {
    loading.value = false
  }
}

async function loadRoles() {
  roles.value = await fetchRoleList()
}

function openCreate() {
  form.value = { username: '', password: '', phone: '', roleId: roles.value[0]?.roleId ?? 0 }
  dialogVisible.value = true
}

async function handleCreate() {
  await createUser(form.value)
  ElMessage.success('用户已创建')
  dialogVisible.value = false
  loadData()
}

async function toggleStatus(row: UserInfoResponse) {
  await updateUser(row.userId, { userStatus: !row.userStatus })
  ElMessage.success('状态已更新')
  loadData()
}

async function handleResetPwd(row: UserInfoResponse) {
  const { value } = await ElMessageBox.prompt('请输入新密码', `重置 ${row.username} 密码`, {
    inputType: 'password',
  })
  if (!value) return
  await resetUserPassword(row.userId, { newPassword: value })
  ElMessage.success('密码已重置')
}

async function handleDelete(row: UserInfoResponse) {
  await ElMessageBox.confirm(`确定删除用户 ${row.username}？`, '提示', { type: 'warning' })
  await deleteUser(row.userId)
  ElMessage.success('已删除')
  loadData()
}

async function changeRole(row: UserInfoResponse, roleId: number) {
  await assignUserRole(row.userId, { roleId })
  ElMessage.success('角色已分配（下次登录生效）')
  loadData()
}

onMounted(async () => {
  await loadRoles()
  await loadData()
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>用户管理</h2>
      <el-button v-if="auth.hasPerm('btn:user:create')" type="primary" @click="openCreate">新增用户</el-button>
    </div>

    <div class="page-card">
      <el-table v-loading="loading" :data="users" border>
        <el-table-column prop="userId" label="ID" width="70" />
        <el-table-column prop="username" label="用户名" width="120" />
        <el-table-column prop="roleName" label="角色" width="120" />
        <el-table-column prop="phone" label="手机号" width="130" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.userStatus ? 'success' : 'danger'" size="small">
              {{ row.userStatus ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" min-width="170" />
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="{ row }">
            <el-select
              v-if="auth.hasPerm('api:user:assign-role')"
              :model-value="row.roleId"
              size="small"
              style="width: 120px; margin-right: 8px"
              @change="(v: number) => changeRole(row, v)"
            >
              <el-option v-for="r in roles" :key="r.roleId" :label="r.roleName" :value="r.roleId" />
            </el-select>
            <el-button v-if="auth.hasPerm('btn:user:edit')" link @click="toggleStatus(row)">
              {{ row.userStatus ? '禁用' : '启用' }}
            </el-button>
            <el-button v-if="auth.hasPerm('btn:user:reset-pwd')" link type="primary" @click="handleResetPwd(row)">重置密码</el-button>
            <el-button v-if="auth.hasPerm('btn:user:delete')" link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" title="新增用户" width="440px">
      <el-form label-width="80px">
        <el-form-item label="用户名"><el-input v-model="form.username" /></el-form-item>
        <el-form-item label="密码"><el-input v-model="form.password" type="password" show-password /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="form.phone" /></el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.roleId" style="width: 100%">
            <el-option v-for="r in roles" :key="r.roleId" :label="r.roleName" :value="r.roleId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleCreate">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>
