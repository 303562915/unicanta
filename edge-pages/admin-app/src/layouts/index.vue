<!-- 官方 Koi-UI layout 入口：按官方实现一次性加载各布局与 ThemeConfig。 -->
<template>
  <div>
    <component :is="LayoutComponent[layout]" v-if="!isMobile" />
    <component :is="LayoutMobile" v-if="isMobile" />
    <component :is="ThemeConfig" />
  </div>
</template>

<script setup lang="ts" name="layout">
import { computed, type Component } from "vue";
import { useScreenStore } from "@/hooks/screen/index.ts";
import useGlobalStore from "@/stores/modules/global.ts";
import ThemeConfig from "@/layouts/components/ThemeConfig/index.vue";
import LayoutVertical from "@/layouts/LayoutVertical/index.vue";
import LayoutColumns from "@/layouts/LayoutColumns/index.vue";
import LayoutClassic from "@/layouts/LayoutClassic/index.vue";
import LayoutHorizontal from "@/layouts/LayoutHorizontal/index.vue";
import LayoutOptimum from "@/layouts/LayoutOptimum/index.vue";
import LayoutMobile from "@/layouts/LayoutMobile/index.vue";

type LayoutType = "vertical" | "columns" | "classic" | "horizontal" | "optimum" | string;
const LayoutComponent: Record<LayoutType, Component> = {
  vertical: LayoutVertical,
  columns: LayoutColumns,
  classic: LayoutClassic,
  horizontal: LayoutHorizontal,
  optimum: LayoutOptimum
};
const globalStore = useGlobalStore();
const layout = computed(() => globalStore.layout);
const { isMobile } = useScreenStore();
</script>
