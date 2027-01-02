import { defineStore } from "pinia";
import { getShowStaticAndDynamicMenuList, getAllBreadcrumbList } from "@/utils/index.ts";
import { staticRouter } from "@/routers/modules/staticRouter";
import { buildAdminMenuTree } from "@/routers/modules/adminMenu";

const authStore = defineStore("auth", {
  state: (): any => ({
    menuList: [], recursiveMenuList: [], breadcrumbList: [], roleList: [], buttonList: [],
    loginUser: { userId: "", loginName: "", sex: "", avatar: "" }
  }),
  actions: {
    async listRouters() {
      const layout = staticRouter.find((route: any) => route.name === "layout");
      const children = (layout?.children || []) as any[];
      this.menuList = children;
      // 路由保持扁平供 Router/Tabs 使用；侧栏菜单用分组树展示。
      // Never load the upstream demo authMenu.json: it exposes routes that do not exist in this app.
      this.recursiveMenuList = getShowStaticAndDynamicMenuList(buildAdminMenuTree(children));
      this.breadcrumbList = staticRouter;
    },
    async getLoginUserInfo() {
      this.roleList = [];
      this.buttonList = [];
      this.loginUser = { userId: "admin", loginName: "管理员", sex: "", avatar: "" };
    }
  },
  getters: {
    getButtonList: (state) => state.buttonList,
    getMenuList: (state) => state.menuList,
    showMenuList: (state) => state.recursiveMenuList,
    getBreadcrumbList: (state) => getAllBreadcrumbList(state.breadcrumbList)
  }
});
export default authStore;
