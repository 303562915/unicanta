import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
import UnoCSS from "unocss/vite";
import { createSvgIconsPlugin } from "vite-plugin-svg-icons";
import path from "node:path";

export default defineConfig({
  base: "/",
  publicDir: false,
  plugins: [
    vue(),
    UnoCSS(),
    createSvgIconsPlugin({ iconDirs: [path.resolve(__dirname, "src/assets/icons")], symbolId: "icon-[dir]-[name]" })
  ],
  resolve: { alias: { "@": path.resolve(__dirname, "src") } },
  css: {
    preprocessorOptions: {
      scss: { additionalData: '@use "@/styles/variable.scss" as *;' }
    }
  },
  build: {
    outDir: path.resolve(__dirname, "dist"),
    emptyOutDir: true,
    assetsDir: "admin-assets",
    rollupOptions: {
      // Named HTML input keeps the existing public/index.html untouched and emits public/admin.html.
      input: { admin: path.resolve(__dirname, "admin.html") }
    }
  }
});
