import type { RouteRecordRaw } from "vue-router";
import Layout from "@/layouts/index.vue";
import Dashboard from "@/views/admin/Dashboard.vue";
import Users from "@/views/admin/Users.vue";
import Bans from "@/views/admin/Bans.vue";
import Content from "@/views/admin/Content.vue";
import BugReports from "@/views/admin/BugReports.vue";
import CommentReports from "@/views/admin/CommentReports.vue";
import Airports from "@/views/admin/Airports.vue";
import AirportReviews from "@/views/admin/AirportReviews.vue";
import CrowdAirports from "@/views/admin/CrowdAirports.vue";
import ResearchApplications from "@/views/admin/ResearchApplications.vue";
import Sponsors from "@/views/admin/Sponsors.vue";
import Audit from "@/views/admin/Audit.vue";
import SharedPlans from "@/views/admin/SharedPlans.vue";
import Chat from "@/views/admin/Chat.vue";
import ChatMessages from "@/views/admin/ChatMessages.vue";
import Recommendations from "@/views/admin/Recommendations.vue";
import Fixes from "@/views/admin/Fixes.vue";
import Points from "@/views/admin/Points.vue";
import HyperOS from "@/views/admin/HyperOS.vue";
import Diagnostics from "@/views/admin/Diagnostics.vue";
import System from "@/views/admin/System.vue";
import Access from "@/views/admin/Access.vue";
import Tools from "@/views/admin/Tools.vue";
import Login from "@/views/login/index.vue";

export const layoutRouter: RouteRecordRaw[] = [
  { path: "/login", name: "login", component: Login, meta: { title: "管理员登录" } }
];

export const staticRouter: RouteRecordRaw[] = [
  {
    path: "/", name: "layout", component: Layout, redirect: "/dashboard",
    meta: { menuId: "-1", title: "UniCanta", icon: "HomeFilled", isVisible: "1", isKeepAlive: "1", isTag: "0", isAffix: "1" },
    // 页面路由保持扁平；侧栏一级分组在 adminMenu.ts 中组装。
    children: [
      { path: "/dashboard", name: "dashboardPage", component: Dashboard, meta: { menuId: "-9", title: "运营概览", icon: "DataAnalysis", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "1" } },
      { path: "/users", name: "usersPage", component: Users, meta: { menuId: "-3", title: "用户管理", icon: "User", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/bans", name: "bansPage", component: Bans, meta: { menuId: "-4", title: "封禁管理", icon: "Lock", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/content", name: "contentPage", component: Content, meta: { menuId: "-5", title: "内容审核", icon: "Document", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/bug-reports", name: "bugReportsPage", component: BugReports, meta: { menuId: "-23", title: "软件反馈", icon: "Warning", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/comment-reports", name: "commentReportsPage", component: CommentReports, meta: { menuId: "-21", title: "评论判官", icon: "ChatDotRound", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/shared-plans", name: "sharedPlansPage", component: SharedPlans, meta: { menuId: "-11", title: "分享方案", icon: "Files", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/chat", name: "chatPage", component: Chat, meta: { menuId: "-12", title: "群聊管理", icon: "ChatDotRound", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/chat-messages", name: "chatMessagesPage", component: ChatMessages, meta: { menuId: "-22", title: "群消息", icon: "ChatLineSquare", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/airports", name: "airportsPage", component: Airports, meta: { menuId: "-8", title: "机场管理", icon: "Position", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/crowd-airports", name: "crowdAirportsPage", component: CrowdAirports, meta: { menuId: "-24", title: "众筹管理", icon: "Money", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/airport-reviews", name: "airportReviewsPage", component: AirportReviews, meta: { menuId: "-7", title: "机场评价", icon: "Star", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/research-applications", name: "researchApplicationsPage", component: ResearchApplications, meta: { menuId: "-25", title: "科研助手审核", icon: "Reading", isVisible: "1", isKeepAlive: "0", isTag: "1", isAffix: "0" } },
      { path: "/recommendations", name: "recommendationsPage", component: Recommendations, meta: { menuId: "-13", title: "软件管理", icon: "List", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/fixes", name: "fixesPage", component: Fixes, meta: { menuId: "-14", title: "社区修正审核", icon: "EditPen", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/sponsors", name: "sponsorsPage", component: Sponsors, meta: { menuId: "-6", title: "赞助审核", icon: "Money", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/points", name: "pointsPage", component: Points, meta: { menuId: "-15", title: "积分与兑换", icon: "Coin", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/hyperos", name: "hyperosPage", component: HyperOS, meta: { menuId: "-16", title: "HyperOS 管理", icon: "Monitor", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/diagnostics", name: "diagnosticsPage", component: Diagnostics, meta: { menuId: "-17", title: "诊断工作台", icon: "DataAnalysis", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/audit", name: "auditPage", component: Audit, meta: { menuId: "-10", title: "审计日志", icon: "Tickets", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/system", name: "systemPage", component: System, meta: { menuId: "-18", title: "系统配置", icon: "Setting", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/access", name: "accessPage", component: Access, meta: { menuId: "-19", title: "管理员权限", icon: "Key", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/tools", name: "toolsPage", component: Tools, meta: { menuId: "-20", title: "导出与运营工具", icon: "Tools", isVisible: "1", isKeepAlive: "1", isTag: "1", isAffix: "0" } },
      { path: "/overview", name: "overviewPage", redirect: "/dashboard", meta: { title: "旧版数据概览", isVisible: "0", isTag: "0" } }
    ]
  },
  { path: "/:pathMatch(.*)*", redirect: "/dashboard" }
];
export const errorRouter: RouteRecordRaw[] = [];
