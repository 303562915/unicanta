<template><AdminWorkbench title="分享方案" subtitle="表格里可直接隐藏/恢复方案与评论，其他操作只需选行后填表" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const visibleStatus = [{ label: '可见', value: 'visible' }, { label: '已隐藏', value: 'hidden' }, { label: '全部', value: 'all' }];
const planActions: AdminRowAction[] = [
  { label: (row) => row.hidden ? '恢复' : '隐藏', action: 'shared-plan-moderate', dangerous: true, payload: (row) => ({ id: row.id, hidden: !row.hidden, reason: row.hidden ? '后台恢复方案' : '后台隐藏方案' }), confirm: (row) => row.hidden ? '确认恢复该分享方案？' : '确认隐藏该分享方案？' },
];
const commentActions: AdminRowAction[] = [
  { label: (row) => row.hidden ? '恢复' : '隐藏', action: 'shared-plan-comment-moderate', dangerous: true, payload: (row) => ({ id: row.id, hidden: !row.hidden, reason: row.hidden ? '后台恢复评论' : '后台隐藏评论' }), confirm: (row) => row.hidden ? '确认恢复该评论？' : '确认隐藏该评论？' },
];
const views: AdminViewSpec[] = [
  { label: '分享方案', action: 'shared-plans', detailAction: 'shared-plan-detail', statusOptions: visibleStatus, rowActions: planActions },
  { label: '方案评论', action: 'shared-plan-comments', statusOptions: visibleStatus, extraFilters: [{ key: 'plan_id', label: '方案ID', placeholder: '分享方案ID' }], rowActions: commentActions },
];
const actions: AdminActionSpec[] = [
  { label: '隐藏方案', action: 'shared-plan-moderate', defaults: { id: '', hidden: true, reason: '违规内容' }, dangerous: true },
  { label: '恢复方案', action: 'shared-plan-moderate', defaults: { id: '', hidden: false, reason: '后台恢复方案' }, dangerous: true },
  { label: '隐藏评论', action: 'shared-plan-comment-moderate', defaults: { id: '', hidden: true, reason: '违规内容' }, dangerous: true },
  { label: '恢复评论', action: 'shared-plan-comment-moderate', defaults: { id: '', hidden: false, reason: '后台恢复评论' }, dangerous: true },
];
</script>
