<template>
  <div class="koi-login">
    <el-card class="koi-login-card" shadow="always">
      <div class="koi-login-brand"><div class="koi-logo-mark"><img :src="logoUrl" alt="UniCanta" /></div><div><strong>UniCanta</strong><small>Operations Center</small></div></div>
      <h1>管理员登录</h1><p class="koi-muted">Koi UI · Edge D1 管理控制台</p>
      <el-form @submit.prevent="submit">
        <el-form-item :error="error"><el-input v-model="token" type="password" show-password size="large" placeholder="管理员 token" autocomplete="off" @keyup.enter="submit" /></el-form-item>
        <el-button type="primary" size="large" :loading="loading" class="koi-login-button" @click="submit">进入控制台</el-button>
      </el-form>
      <div class="koi-login-meta"><span>Edge Pages</span><span>no-store</span></div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { adminApi } from "../../api/admin";
import logoUrl from "@/assets/images/logo/logo.webp";
import useUserStore from "../../stores/modules/user.ts";
import useAuthStore from "../../stores/modules/auth.ts";
const router = useRouter();
const userStore = useUserStore();
const authStore = useAuthStore();
const token = ref("");
const error = ref("");
const loading = ref(false);
const submit = async () => {
  error.value = "";
  if (!token.value.trim()) { error.value = "请输入管理员 token"; return; }
  loading.value = true;
  try {
    await adminApi.check(token.value.trim());
    userStore.setToken(token.value.trim());
    await authStore.listRouters();
    await authStore.getLoginUserInfo();
    ElMessage.success("登录成功");
    router.replace("/overview");
  } catch (e) {
    error.value = e instanceof Error ? e.message : "登录失败";
  } finally {
    loading.value = false;
  }
};
</script>
