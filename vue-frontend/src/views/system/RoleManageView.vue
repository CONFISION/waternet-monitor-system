<script setup lang="ts">
import { ref, onMounted, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import type { ElTree } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { fetchRoleList, fetchRolePermissionIds, assignRolePermissions, fetchPermissionTree } from '@/api/role'
import type { RoleResponse } from '@/api/role'
import type { PermissionTreeNode } from '@/types/auth'

/** 角色权限管理：为角色勾选权限树 */
const auth = useAuthStore()
const roles = ref<RoleResponse[]>([])
const permTree = ref<PermissionTreeNode[]>([])
const selectedRoleId = ref<number | null>(null)
const checkedPermIds = ref<number[]>([])
const loading = ref(false)
const treeRef = ref<InstanceType<typeof ElTree>>()

async function loadRoles() {
  roles.value = await fetchRoleList()
  if (roles.value.length && selectedRoleId.value === null) {
    selectedRoleId.value = roles.value[0].roleId
    await loadRolePerms()
  }
}

async function loadPermTree() {
  permTree.value = await fetchPermissionTree()
}

async function syncTreeCheckedKeys() {
  await nextTick()
  treeRef.value?.setCheckedKeys(checkedPermIds.value, false)
}

async function loadRolePerms() {
  if (selectedRoleId.value === null) return
  loading.value = true
  checkedPermIds.value = []
  await syncTreeCheckedKeys()
  try {
    checkedPermIds.value = await fetchRolePermissionIds(selectedRoleId.value)
    await syncTreeCheckedKeys()
  } finally {
    loading.value = false
  }
}

async function savePermissions() {
  if (selectedRoleId.value === null || !treeRef.value) return
  const ids = treeRef.value.getCheckedKeys(false) as number[]
  await assignRolePermissions(selectedRoleId.value, ids)
  ElMessage.success('权限已保存')
}

onMounted(async () => {
  // 先渲染权限树，再加载角色勾选，避免 default-checked-keys 与异步数据竞态
  await loadPermTree()
  await loadRoles()
})
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>角色权限</h2>
      <el-button v-if="auth.hasPerm('api:role:assign-perm')" type="primary" :disabled="selectedRoleId === null" @click="savePermissions">
        保存权限
      </el-button>
    </div>

    <div class="page-card role-panel">
      <el-form :inline="true">
        <el-form-item label="选择角色">
          <el-select v-model="selectedRoleId" style="width: 200px" @change="loadRolePerms">
            <el-option v-for="r in roles" :key="r.roleId" :label="r.roleName" :value="r.roleId" />
          </el-select>
        </el-form-item>
      </el-form>

      <el-tree
        ref="treeRef"
        v-loading="loading"
        :data="permTree"
        show-checkbox
        node-key="id"
        :props="{ label: 'name', children: 'children' }"
        :check-strictly="true"
      />
    </div>
  </div>
</template>

<style scoped>
.role-panel {
  min-height: 480px;
}
</style>
