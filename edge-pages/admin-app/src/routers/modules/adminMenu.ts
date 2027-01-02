import type { RouteRecordRaw } from "vue-router";

/**
 * 后台侧栏的一级分组。
 *
 * 路由仍保持扁平（`staticRouter` 的 children），这里只把叶子页面归到可折叠的分组里，
 * 避免每个页面都平铺在侧栏顶层。新增页面时把它加进对应分组；未分组的页面会自动保留在
 * 侧栏末尾，不会因为漏配分组而从菜单消失。
 */
export const ADMIN_MENU_GROUPS = [
  { key: "users-security", title: "用户与安全", icon: "UserFilled", menuId: "-101", paths: ["/users", "/bans"] },
  { key: "community-chat", title: "社区与聊天", icon: "ChatDotRound", menuId: "-102", paths: ["/content", "/bug-reports", "/comment-reports", "/shared-plans", "/chat", "/chat-messages"] },
  { key: "airports", title: "机场", icon: "Position", menuId: "-103", paths: ["/airports", "/crowd-airports", "/airport-reviews", "/research-applications"] },
  { key: "recommend-fixes", title: "推荐与修正", icon: "List", menuId: "-104", paths: ["/recommendations", "/fixes"] },
  { key: "operations-business", title: "运营与商业", icon: "Money", menuId: "-105", paths: ["/sponsors", "/points"] },
  { key: "device-system", title: "机型与系统", icon: "Monitor", menuId: "-106", paths: ["/hyperos", "/diagnostics"] },
  { key: "system-audit", title: "系统与审计", icon: "Setting", menuId: "-107", paths: ["/system", "/audit", "/access", "/tools"] },
] as const;

export type AdminMenuGroup = (typeof ADMIN_MENU_GROUPS)[number];

/**
 * 把扁平的页面路由组装成“运营概览 + 若干一级分组”的菜单树。
 * 只构造菜单展示数据，不改变 Vue Router 的注册结构。
 */
export function buildAdminMenuTree(routes: RouteRecordRaw[] | any[]): any[] {
  const list = Array.isArray(routes) ? routes : [];
  const byPath = new Map<string, any>();
  for (const route of list) {
    if (route?.path) byPath.set(route.path, route);
  }

  const used = new Set<string>();
  const tree: any[] = [];
  const dashboard = byPath.get("/dashboard");
  if (dashboard) {
    used.add(dashboard.path);
    tree.push(dashboard);
  }

  for (const group of ADMIN_MENU_GROUPS) {
    const children = group.paths.map((path) => byPath.get(path)).filter(Boolean);
    if (children.length === 0) continue;
    children.forEach((child) => used.add(child.path));
    tree.push({
      path: `/group/${group.key}`,
      name: `menuGroup-${group.key}`,
      meta: {
        menuId: group.menuId,
        title: group.title,
        icon: group.icon,
        isVisible: "1",
        isKeepAlive: "0",
        isTag: "0",
        isAffix: "0",
      },
      children,
    });
  }

  // 尚未归类的新页面仍然显示在末尾，避免漏配分组后页面从侧栏消失。
  for (const route of list) {
    if (route?.path && !used.has(route.path)) tree.push(route);
  }

  return tree;
}
