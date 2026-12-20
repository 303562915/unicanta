<template>
  <el-config-provider :locale="locale" :size="dimension">
    <router-view />
  </el-config-provider>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted } from "vue";
import { useI18n } from "vue-i18n";
import zhCn from "element-plus/es/locale/lang/zh-cn";
import en from "element-plus/es/locale/lang/en";
import { getBrowserLang } from "./utils/index.ts";
import { useTheme } from "./utils/theme.ts";
import useGlobalStore from "./stores/modules/global.ts";
const globalStore = useGlobalStore();
const dimension = computed(() => globalStore.dimension);
const { initThemeConfig } = useTheme();
const i18n = useI18n();
const locale = computed(() => globalStore.language === "zh" || getBrowserLang() === "zh" ? zhCn : en);
onMounted(() => {
  nextTick(() => initThemeConfig());
  i18n.locale.value = globalStore.language || "zh";
});
</script>
