<template><AdminWorkbench title="用户与身份档案" subtitle="表格里可直接封禁/解封，其他操作只需选中行后填表" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const userStatus = [{ label: '全部', value: 'all' }, { label: '正常', value: 'active' }, { label: '已封禁', value: 'banned' }];
const userActions: AdminRowAction[] = [
  { label: '封禁', action: 'ban-v2', dangerous: true, when: (row) => !row.banned, payload: (row) => ({ user_id: row.id, kinds: ['user', 'device', 'token'], reason: '后台封禁' }), confirm: (row) => `确认封禁用户 ${String(row.name || row.id)}（用户、设备指纹、Token 指纹）？` },
  { label: '解封', action: 'unban-v2', dangerous: true, when: (row) => Boolean(row.banned), payload: (row) => ({ id: `user:${String(row.id)}`, kind: 'user', include_fingerprints: true }), confirm: (row) => `确认解封用户 ${String(row.name || row.id)}？` },
];
const views: AdminViewSpec[] = [
  { label: '用户', action: 'users-v2', detailAction: 'user-detail-v2', statusOptions: userStatus, rowActions: userActions },
];
const actions: AdminActionSpec[] = [
  { label: '封禁用户', action: 'ban-v2', defaults: { user_id: '', kinds: ['user', 'device', 'token'], reason: '' }, dangerous: true },
  { label: '解封用户', action: 'unban-v2', defaults: { id: '', kind: 'user' }, dangerous: true },
  { label: '保存内部备注', action: 'user-note-save', defaults: { user_id: '', note: '', tags: [] } },
];
</script>
