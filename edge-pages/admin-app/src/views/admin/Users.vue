<template><AdminWorkbench title="用户与身份档案" subtitle="分页查询用户、查看身份聚合详情，封禁/解封与内部备注均经服务端校验并审计" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const userStatus = [{ label: '全部', value: 'all' }, { label: '正常', value: 'active' }, { label: '已封禁', value: 'banned' }];
const views: AdminViewSpec[] = [
  { label: '用户', action: 'users-v2', detailAction: 'user-detail-v2', statusOptions: userStatus },
];
const actions: AdminActionSpec[] = [
  { label: '封禁用户', action: 'ban-v2', defaults: { user_id: '', kinds: ['user', 'device', 'token'], reason: '' }, dangerous: true },
  { label: '解封用户', action: 'unban-v2', defaults: { id: '', kind: 'user' }, dangerous: true },
  { label: '保存内部备注', action: 'user-note-save', defaults: { user_id: '', note: '', tags: [] } },
];
</script>
