<template><AdminWorkbench title="HyperOS 与机型目录" subtitle="查询发布、机型、评价、订阅主题及订阅状态；评价隐藏/恢复附审核理由" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const hiddenOptions = [{ label: '隐藏', value: '1' }, { label: '可见', value: '0' }];
const targetOptions = [{ label: '设备', value: 'device' }, { label: '系统', value: 'system' }];
const views: AdminViewSpec[] = [
  { label: '发布', action: 'hyperos-releases' },
  { label: '机型', action: 'hyperos-devices' },
  {
    label: '评价', action: 'hyperos-reviews',
    extraFilters: [
      { key: 'hidden', label: '可见状态', options: hiddenOptions },
      { key: 'target_type', label: '目标', options: targetOptions },
      { key: 'rating', label: '星级', placeholder: '1-5' },
    ],
  },
  { label: '订阅主题', action: 'hyperos-topics' },
  { label: '订阅', action: 'hyperos-subscriptions' },
];
const actions: AdminActionSpec[] = [
  { label: '隐藏评价', action: 'hyperos-review-moderate', defaults: { id: '', hidden: true, reason: '' }, dangerous: true },
  { label: '恢复评价', action: 'hyperos-review-moderate', defaults: { id: '', hidden: false, reason: '' }, dangerous: true },
  { label: '读取目录元数据', action: 'hyperos-metadata', readOnly: true },
];
</script>
