import { defineStore } from "pinia";
import { adminApi } from "../api/admin";
const TOKEN_KEY = "canta_admin_token_v2";
export const useAuthStore = defineStore("auth", {
  state: () => ({ token: sessionStorage.getItem(TOKEN_KEY) || "" }),
  actions: {
    async login(value: string) {
      const token = value.trim();
      if (!token) throw new Error("请输入管理员 token");
      await adminApi.check(token);
      this.token = token;
      sessionStorage.setItem(TOKEN_KEY, token);
    },
    logout() { this.token = ""; sessionStorage.removeItem(TOKEN_KEY); }
  }
});
