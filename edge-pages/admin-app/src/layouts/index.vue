<template>
  <el-container class="koi-layout">
    <el-aside class="koi-aside" :width="globalStore.isCollapse ? '64px' : `${globalStore.menuWidth}px`">
      <div class="koi-logo">
        <div class="koi-logo-mark">UC</div>
        <div v-if="!globalStore.isCollapse" class="koi-logo-copy"><strong>UniCanta</strong><span>Operations Center</span></div>
      </div>
      <el-menu :default-active="route.path" :collapse="globalStore.isCollapse" class="koi-menu" @select="go">
        <el-menu-item v-for="item in menuItems" :key="item.path" :index="item.path">
          <el-icon><component :is="item.icon" /></el-icon><template #title>{{ item.title }}</template>
        </el-menu-item>
      </el-menu>
      <div v-if="!globalStore.isCollapse" class="koi-aside-foot">D1 管理域<br /><small>Edge Pages · no-store</small></div>
    </el-aside>
    <el-container>
      <el-header class="koi-header">
        <div class="koi-header-left">
          <el-button class="koi-icon" text :icon="globalStore.isCollapse ? DArrowRight : DArrowLeft" @click="globalStore.toggleCollapse()" />
          <el-breadcrumb separator="/" class="koi-breadcrumb"><el-breadcrumb-item>UniCanta</el-breadcrumb-item><el-breadcrumb-item>{{ String(route.meta.title || '') }}</el-breadcrumb-item></el-breadcrumb>
        </div>
        <div class="koi-toolbar">
          <el-tooltip content="刷新当前页"><el-button class="koi-icon" text :icon="Refresh" @click="refresh" /></el-tooltip>
          <el-tooltip :content="globalStore.isDark ? '浅色模式' : '暗黑模式'"><el-button class="koi-icon" text :icon="globalStore.isDark ? Sunny : Moon" @click="globalStore.toggleDark()" /></el-tooltip>
          <el-dropdown @command="onCommand"><span class="koi-user"><el-avatar :size="30">UC</el-avatar><span>管理员</span><el-icon><ArrowDown /></el-icon></span><template #dropdown><el-dropdown-menu><el-dropdown-item command="logout">退出登录</el-dropdown-item></el-dropdown-menu></template></el-dropdown>
        </div>
      </el-header>
      <el-main class="koi-main"><router-view /></el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from "vue-router";
import { DArrowLeft, DArrowRight, Refresh, Moon, Sunny, ArrowDown, Odometer, User, CircleClose, Document, Present } from "@element-plus/icons-vue";
import { useGlobalStore } from "../stores/global";
import { useAuthStore } from "../stores/auth";
const route = useRoute();
const router = useRouter();
const globalStore = useGlobalStore();
const authStore = useAuthStore();
const menuItems = [
  { path: "/overview", title: "概览", icon: Odometer },
  { path: "/users", title: "用户", icon: User },
  { path: "/bans", title: "封禁", icon: CircleClose },
  { path: "/content", title: "内容审核", icon: Document },
  { path: "/sponsors", title: "赞助审核", icon: Present }
];
const go = (path: string) => router.push(path);
const refresh = () => window.dispatchEvent(new CustomEvent("koi-admin-refresh"));
const onCommand = (command: string) => { if (command === "logout") { authStore.logout(); router.replace("/login"); } };
</script>
