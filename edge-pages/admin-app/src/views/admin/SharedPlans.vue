<template><AdminWorkbench title="分享方案" subtitle="查看方案、上下文与评论，隐藏或恢复均填写可追溯理由" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const visibleStatus = [{ label: '可见', value: 'visible' }, { label: '已隐藏', value: 'hidden' }, { label: '全部', value: 'all' }];
const views: AdminViewSpec[] = [
  { label: '分享方案', action: 'shared-plans', detailAction: 'shared-plan-detail', statusOptions: visibleStatus },
  { label: '方案评论', action: 'shared-plan-comments', statusOptions: visibleStatus, extraFilters: [{ key: 'plan_id', label: '方案 ID', placeholder: '分享方案 ID' }] },
];
const actions: AdminActionSpec[] = [
  { label: '隐藏方案', action: 'shared-plan-moderate', defaults: { id: '', hidden: true, reason: '' }, dangerous: true },
  { label: '恢复方案', action: 'shared-plan-moderate', defaults: { id: '', hidden: false, reason: '' }, dangerous: true },
  { label: '隐藏评论', action: 'shared-plan-comment-moderate', defaults: { id: '', hidden: true, reason: '' }, dangerous: true },
  { label: '恢复评论', action: 'shared-plan-comment-moderate', defaults: { id: '', hidden: false, reason: '' }, dangerous: true },
];
</script>
