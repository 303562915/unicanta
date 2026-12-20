import { defineStore } from "pinia";

const TOKEN_KEY = "canta_admin_token_v2";

const userStore = defineStore("user", {
  state: () => ({
    token: sessionStorage.getItem(TOKEN_KEY) || "",
    loginName: "管理员"
  }),
  actions: {
    setToken(token: string) {
      this.token = token;
      if (token) sessionStorage.setItem(TOKEN_KEY, token);
      else sessionStorage.removeItem(TOKEN_KEY);
    },
    setLoginName(loginName: string) {
      this.loginName = loginName;
    }
  }
});

export default userStore;
