<template><AdminWorkbench title="群聊管理" subtitle="查询群组、成员、消息与群详情；表格里可直接撤回/恢复消息、移除成员，已移除成员可一键恢复" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const groupStatus = [{ label: '全部', value: 'all' }, { label: '活跃', value: 'active' }, { label: '有公告', value: 'has_announcement' }, { label: '有邀请', value: 'invite' }];
const messageStatus = [{ label: '全部', value: 'all' }, { label: '可见', value: 'visible' }, { label: '已撤回', value: 'removed' }];
const memberActions: AdminRowAction[] = [
  { label: '移除成员', action: 'chat-member-remove', dangerous: true, when: (row) => Boolean(row.member), payload: (row, ctx) => ({ conversation_id: ctx.contextId || '', member: row.member, reason: '后台移除成员' }), confirm: (row) => `确认把成员 ${String(row.member_name || row.member || '')} 移出群聊？` },
];
const messageActions: AdminRowAction[] = [
  { label: (row) => row.removed ? '恢复' : '撤回', action: 'chat-message-moderate', dangerous: true, payload: (row) => ({ id: row.id, removed: !row.removed, reason: row.removed ? '后台恢复消息' : '后台撤回消息' }), confirm: (row) => row.removed ? '确认恢复该消息？' : '确认撤回该消息？' },
];
const groupActions: AdminRowAction[] = [
  { label: '消息', to: (row) => `/chat-messages?group_id=${encodeURIComponent(String(row.id))}` },
  { label: '编辑群资料', action: 'chat-group-update', payload: (row) => ({ id: row.id, title: String(row.title || ''), intro: String(row.intro || ''), announcement: String(row.announcement || '') }), fields: [
    { key: 'title', label: '群名称', required: true }, { key: 'intro', label: '群简介', type: 'textarea' }, { key: 'announcement', label: '群公告', type: 'textarea' },
  ], confirm: (row) => `保存群组「${String(row.title || row.id)}」的资料？` },
];
const views: AdminViewSpec[] = [
  { label: '群组', action: 'chat-groups', statusOptions: groupStatus, rowActions: groupActions },
  { label: '成员', action: 'chat-group-members', defaults: { id: '' }, rowActions: memberActions },
  { label: '消息', action: 'chat-messages', defaults: { group_id: '' }, statusOptions: messageStatus, rowActions: messageActions },
];
const actions: AdminActionSpec[] = [
  { label: '撤回消息', action: 'chat-message-moderate', defaults: { id: '', removed: true, reason: '' }, dangerous: true },
  { label: '恢复消息', action: 'chat-message-moderate', defaults: { id: '', removed: false, reason: '' }, dangerous: true },
  { label: '移除群成员', action: 'chat-member-remove', defaults: { conversation_id: '', member: '', reason: '' }, dangerous: true },
  { label: '恢复移除成员', action: 'chat-member-restore', defaults: { removal_id: '', reason: '' }, dangerous: true },
];
</script>
