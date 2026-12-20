import { createRouter, createWebHashHistory } from "vue-router";
import { layoutRouter, staticRouter, errorRouter } from "./modules/staticRouter";
import nprogress from "@/utils/nprogress";
import useUserStore from "@/stores/modules/user.ts";
import useAuthStore from "@/stores/modules/auth.ts";
import { LOGIN_URL } from "@/config/index.ts";

const router = createRouter({
  history: createWebHashHistory("/admin"),
  routes: [...layoutRouter, ...staticRouter, ...errorRouter],
  strict: false,
  scrollBehavior: () => ({ left: 0, top: 0 })
});

router.beforeEach(async (to) => {
  nprogress.start();
  document.title = String(to.meta?.title || "UniCanta · Koi Admin");
  const userStore = useUserStore();
  const authStore = useAuthStore();
  if (to.path === LOGIN_URL) {
    if (userStore.token) return { path: "/overview", replace: true };
    return true;
  }
  if (!userStore.token) return { path: LOGIN_URL, replace: true };
  if (!authStore.getMenuList.length) {
    await authStore.listRouters();
    await authStore.getLoginUserInfo();
  }
  return true;
});
router.afterEach(() => nprogress.done());
export default router;
