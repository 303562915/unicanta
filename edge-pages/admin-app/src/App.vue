<template>
  <el-config-provider :locale="zhCn" :size="dimension">
    <router-view />
  </el-config-provider>
</template>

<script setup lang="ts">
import { computed } from "vue";
import zhCn from "element-plus/es/locale/lang/zh-cn";
import { useGlobalStore } from "./stores/global";
const globalStore = useGlobalStore();
const dimension = computed(() => globalStore.dimension);
</script>
