<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter, RouterView } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { resetDynamicRoutesFlag } from '@/router'
import { MENU_ICON_MAP } from '@/router/routes'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import { ElMessageBox } from 'element-plus'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

/** 当前激活菜单路径 */
const activeMenu = computed(() => route.path)

/** 侧边栏菜单项（来自 RBAC 动态菜单） */
const menuItems = computed(() =>
  auth.menus.map((m) => ({
    code: m.code,
    name: m.name,
    path: m.routePath,
    icon: (ElementPlusIconsVue as Record<string, unknown>)[MENU_ICON_MAP[m.code] ?? 'Menu'],
  })),
)

const appTitle = import.meta.env.VITE_APP_TITLE ?? '智慧供水管网管理系统'

async function handleLogout() {
  await ElMessageBox.confirm('确定退出当前账号？', '提示', { type: 'warning' })
  await auth.logout()
  resetDynamicRoutesFlag()
  router.push('/login')
}
</script>

<template>
  <el-container class="main-layout">
    <el-aside width="220px" class="main-layout__aside">
      <div class="logo">
        <span class="logo__icon">💧</span>
        <span class="logo__text">供水管网</span>
      </div>
      <el-menu
        :default-active="activeMenu"
        background-color="#001529"
        text-color="rgba(255,255,255,0.75)"
        active-text-color="#fff"
        router
      >
        <el-menu-item v-for="item in menuItems" :key="item.path" :index="item.path">
          <el-icon v-if="item.icon"><component :is="item.icon" /></el-icon>
          <span>{{ item.name }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="main-layout__header">
        <div class="header-left">{{ appTitle }}</div>
        <div class="header-right">
          <el-tag size="small" type="info">{{ auth.roleName }}</el-tag>
          <span class="username">{{ auth.username }}</span>
          <el-button link type="primary" @click="handleLogout">退出</el-button>
        </div>
      </el-header>
      <el-main class="main-layout__main">
        <RouterView />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped lang="scss">
.main-layout {
  height: 100vh;

  &__aside {
    background: #001529;
    display: flex;
    flex-direction: column;
  }

  &__header {
    background: #fff;
    display: flex;
    align-items: center;
    justify-content: space-between;
    box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
    padding: 0 20px;
  }

  &__main {
    padding: 0;
    overflow: auto;
    background: #f0f2f5;
  }
}

.logo {
  height: 56px;
  display: flex;
  align-items: center;
  padding: 0 20px;
  color: #fff;
  font-weight: 600;
  font-size: 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);

  &__icon {
    margin-right: 8px;
    font-size: 20px;
  }
}

.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.username {
  color: #595959;
  font-size: 14px;
}

:deep(.el-menu) {
  border-right: none;
}

:deep(.el-menu-item.is-active) {
  background-color: #1677ff !important;
}
</style>
