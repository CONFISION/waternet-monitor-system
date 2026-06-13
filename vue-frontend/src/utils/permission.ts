import type { PermissionTreeNode } from '@/types/auth'

/**
 * 判断当前用户是否拥有指定权限编码。
 * 超级管理员通常拥有全部 permissions，由后端下发。
 */
export function hasPermission(permissions: string[], code: string): boolean {
  return permissions.includes(code)
}

/**
 * 从权限树中提取 type=1 的菜单节点（不含按钮子节点用于侧边栏展示）。
 * 后端 PermissionType.MENU = 1
 */
export function extractMenuRoutes(menus: PermissionTreeNode[]): PermissionTreeNode[] {
  return menus
    .filter((m) => m.type === 1 && m.routePath)
    .map((m) => ({
      ...m,
      children: m.children?.filter((c) => c.type === 1) ?? [],
    }))
}

/**
 * 根据路由 path 在菜单树中查找对应节点。
 */
export function findMenuByPath(menus: PermissionTreeNode[], path: string): PermissionTreeNode | undefined {
  for (const menu of menus) {
    if (menu.routePath === path) {
      return menu
    }
    const child = findMenuByPath(menu.children ?? [], path)
    if (child) {
      return child
    }
  }
  return undefined
}
