import { defineStore } from "pinia";
export const useGlobalStore = defineStore("global", {
  state: () => ({ isCollapse: false, isDark: false, dimension: "default" as "default" | "large" | "small", menuWidth: 220 }),
  actions: { toggleCollapse() { this.isCollapse = !this.isCollapse; }, toggleDark() { this.isDark = !this.isDark; document.documentElement.classList.toggle("dark", this.isDark); } }
});
