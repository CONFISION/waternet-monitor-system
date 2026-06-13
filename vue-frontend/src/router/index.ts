import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { ROUTE_COMPONENT_MAP } from './routes'

/** 静态路由：登录页 + 主布局壳 + 错误页 */
const staticRoutes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { public: true, title: '登录' },
  },
  {
    path: '/',
    name: 'Layout',
    component: () => import('@/layouts/MainLayout.vue'),
    redirect: '/dashboard',
    children: [],
  },
  {
    path: '/403',
    name: 'Forbidden',
    component: () => import('@/views/error/ForbiddenView.vue'),
    meta: { public: true, title: '无权限' },
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: () => import('@/views/error/NotFoundView.vue'),
    meta: { title: '页面不存在' },
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes: staticRoutes,
})

/** 是否已根据用户菜单注入动态子路由 */
let dynamicRoutesReady = false

/**
 * 根据 RBAC 菜单树向主布局注入子路由。
 * 每个 menu 节点的 routePath 对应一个懒加载页面组件。
 */
export function setupDynamicRoutes(menuPaths: string[]) {
  if (dynamicRoutesReady) return

  const children: RouteRecordRaw[] = menuPaths
    .filter((path) => ROUTE_COMPONENT_MAP[path])
    .map((path) => ({
      path: path.replace(/^\//, ''),
      name: path,
      component: ROUTE_COMPONENT_MAP[path],
      meta: { title: path, requiresAuth: true },
    }))

  children.forEach((route) => {
    router.addRoute('Layout', route)
  })

  dynamicRoutesReady = true
}

/** 登出或切换账号时重置动态路由标记（简单场景刷新页面即可） */
export function resetDynamicRoutesFlag() {
  dynamicRoutesReady = false
}

router.beforeEach(async (to, _from, next) => {
  const auth = useAuthStore()

  if (to.meta.public) {
    if (to.path === '/login' && auth.isLoggedIn) {
      next('/dashboard')
      return
    }
    next()
    return
  }

  if (!auth.isLoggedIn) {
    const token = localStorage.getItem('waternet_access_token')
    if (token && !auth.initialized) {
      await auth.init()
    }
  }

  if (!auth.isLoggedIn) {
    next({ path: '/login', query: { redirect: to.fullPath } })
    return
  }

  if (!dynamicRoutesReady) {
    const paths = auth.menus.map((m) => m.routePath).filter(Boolean) as string[]
    setupDynamicRoutes(paths)
    next({ ...to, replace: true })
    return
  }

  const allowedPaths = auth.menus.map((m) => m.routePath)
  if (to.path !== '/' && !allowedPaths.includes(to.path) && to.name !== 'NotFound') {
    next('/403')
    return
  }

  next()
})

export default router
