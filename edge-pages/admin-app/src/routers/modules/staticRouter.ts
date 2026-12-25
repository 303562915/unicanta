import type { RouteRecordRaw } from "vue-router";
import Layout from "@/layouts/index.vue";
import Overview from "@/views/admin/Overview.vue";
import Users from "@/views/admin/Users.vue";
import Bans from "@/views/admin/Bans.vue";
import Content from "@/views/admin/Content.vue";
import Airports from "@/views/admin/Airports.vue";
import AirportReviews from "@/views/admin/AirportReviews.vue";
import Sponsors from "@/views/admin/Sponsors.vue";
import Login from "@/views/login/index.vue";

export const layoutRouter: RouteRecordRaw[] = [
  { path: "/login", name: "login", component: Login, meta: { title: "管理员登录" } }
];

export const staticRouter: RouteRecordRaw[] = [
  {
    path: "/", name: "layout", component: Layout, redirect: "/overview",
    meta: { menuId: "-1", title: "UniCanta", icon: "koi-home", isVisible: "1", isKeepAlive: "1", isTag: "0", isAffix: "1" },
    children: [
      { path: "/overview", name: "overviewPage", component: Overview, meta: { menuId: "-2", title: "运营概览", icon: "koi-home", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "1" } },
      { path: "/users", name: "usersPage", component: Users, meta: { menuId: "-3", title: "用户管理", icon: "koi-users", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/bans", name: "bansPage", component: Bans, meta: { menuId: "-4", title: "封禁管理", icon: "koi-shield-search", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/content", name: "contentPage", component: Content, meta: { menuId: "-5", title: "内容审核", icon: "koi-document", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/airports", name: "airportsPage", component: Airports, meta: { menuId: "-8", title: "机场管理", icon: "koi-signpost", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/airport-reviews", name: "airportReviewsPage", component: AirportReviews, meta: { menuId: "-7", title: "机场评价管理", icon: "koi-message-like", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/sponsors", name: "sponsorsPage", component: Sponsors, meta: { menuId: "-6", title: "赞助审核", icon: "koi-dollar-square", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } }
    ]
  },
  { path: "/:pathMatch(.*)*", redirect: "/overview" }
];
export const errorRouter: RouteRecordRaw[] = [];
