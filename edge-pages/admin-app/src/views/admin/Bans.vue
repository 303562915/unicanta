<template><AdminWorkbench title="封禁与安全名单" subtitle="按用户ID、设备指纹、Token指纹查询与解封；新增封禁说明：用户ID 是账号编号，设备指纹来自用户详情中的设备标识，Token指纹来自用户详情中的登录凭证指纹" :views="views" :actions="actions" /></template>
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
  {
    label: '新增封禁', action: 'ban-v2', defaults: { user_id: '', kinds: ['user', 'device', 'token'], reason: '违规内容' }, dangerous: true,
    fields: [
      { key: 'user_id', label: '用户ID', type: 'text', required: true, placeholder: '用户详情中的账号编号' },
      { key: 'kinds', label: '封禁类型', type: 'select', multiple: true, options: [{ label: '用户', value: 'user' }, { label: '设备指纹', value: 'device' }, { label: 'Token 指纹', value: 'token' }] },
      { key: 'reason', label: '封禁原因', type: 'select', required: true, allowCreate: true, options: ['违规内容', '广告', '重复', '不实信息', '其他'].map((value) => ({ label: value, value })), placeholder: '选择常用原因或输入自定义' },
    ],
  },
  { label: '解封指定对象', action: 'unban-v2', defaults: { id: '', kind: '' }, dangerous: true },
];
</script>
