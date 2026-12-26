<template><AdminWorkbench title="封禁与安全名单" subtitle="按用户、设备指纹、token 指纹分别查询与解封；表格里可直接解封" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const banKinds = [{ label: '全部', value: 'all' }, { label: '用户', value: 'user' }, { label: '设备指纹', value: 'device' }, { label: 'Token 指纹', value: 'token' }];
const banActions: AdminRowAction[] = [
  { label: '解封', action: 'unban-v2', dangerous: true, payload: (row) => ({ id: row.id, kind: row.kind }), confirm: (row) => `确认解封 ${String(row.name || row.user_id || row.id)}（${String(row.kind)}）？` },
];
const views: AdminViewSpec[] = [
  { label: '封禁名单', action: 'bans-v2', statusOptions: banKinds, rowActions: banActions },
];
const actions: AdminActionSpec[] = [
  { label: '新增封禁', action: 'ban-v2', defaults: { user_id: '', kinds: ['user', 'device', 'token'], reason: '' }, dangerous: true },
  { label: '解封指定对象', action: 'unban-v2', defaults: { id: '', kind: '' }, dangerous: true },
];
</script>
