import { createRouter, createWebHashHistory } from "vue-router";
import Layout from "../layouts/index.vue";
import Login from "../views/login/index.vue";
import Overview from "../views/admin/Overview.vue";
import Users from "../views/admin/Users.vue";
import Bans from "../views/admin/Bans.vue";
import Content from "../views/admin/Content.vue";
import Sponsors from "../views/admin/Sponsors.vue";
import { useAuthStore } from "../stores/auth";

const router = createRouter({
  history: createWebHashHistory("/admin"),
  routes: [
    { path: "/login", name: "login", component: Login, meta: { title: "管理员登录" } },
    {
      path: "/",
      component: Layout,
      redirect: "/overview",
      children: [
        { path: "/overview", component: Overview, meta: { title: "运营概览" } },
        { path: "/users", component: Users, meta: { title: "用户管理" } },
        { path: "/bans", component: Bans, meta: { title: "封禁管理" } },
        { path: "/content", component: Content, meta: { title: "内容审核" } },
        { path: "/sponsors", component: Sponsors, meta: { title: "赞助审核" } }
      ]
    }
  ]
});

router.beforeEach((to) => {
  document.title = `${String(to.meta.title || "UniCanta")}`;
  const auth = useAuthStore();
  if (to.path !== "/login" && !auth.token) return { path: "/login", replace: true };
  if (to.path === "/login" && auth.token) return { path: "/overview", replace: true };
  return true;
});
export default router;
