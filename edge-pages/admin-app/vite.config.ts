import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
import path from "node:path";

export default defineConfig({
  base: "/",
  plugins: [vue()],
  resolve: { alias: { "@": path.resolve(__dirname, "src") } },
  build: {
    outDir: path.resolve(__dirname, "../public"),
    emptyOutDir: false,
    assetsDir: "admin-assets",
    rollupOptions: {
      // Named HTML input keeps the existing public/index.html untouched and emits public/admin.html.
      input: { admin: path.resolve(__dirname, "admin.html") }
    }
  }
});
