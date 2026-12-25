<template><AdminWorkbench title="群聊管理" subtitle="查询群组、成员、消息与群详情；移除成员和消息状态变更需理由并确认" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const groupStatus = [{ label: '全部', value: 'all' }, { label: '活跃', value: 'active' }, { label: '有公告', value: 'has_announcement' }, { label: '有邀请', value: 'invite' }];
const messageStatus = [{ label: '全部', value: 'all' }, { label: '可见', value: 'visible' }, { label: '已撤回', value: 'removed' }];
const views: AdminViewSpec[] = [
  { label: '群组', action: 'chat-groups', detailAction: 'chat-group-detail', statusOptions: groupStatus },
  { label: '成员', action: 'chat-group-members', defaults: { id: '' } },
  { label: '消息', action: 'chat-messages', defaults: { group_id: '' }, statusOptions: messageStatus },
];
const actions: AdminActionSpec[] = [
  { label: '修改群资料', action: 'chat-group-update', defaults: { id: '', title: '', announcement: '', intro: '' } },
  { label: '撤回消息', action: 'chat-message-moderate', defaults: { id: '', removed: true, reason: '' }, dangerous: true },
  { label: '恢复消息', action: 'chat-message-moderate', defaults: { id: '', removed: false, reason: '' }, dangerous: true },
  { label: '移除群成员', action: 'chat-member-remove', defaults: { conversation_id: '', member: '', reason: '' }, dangerous: true },
  { label: '恢复移除成员', action: 'chat-member-restore', defaults: { removal_id: '', reason: '' }, dangerous: true },
];
</script>
