<template><AdminWorkbench title="赞助审核与榜单" subtitle="表格里可直接通过/驳回/重开申报、隐藏/显示榜单条目；其他操作只需选中行后填表" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const claimStatus = [{ label: '待核对', value: 'pending' }, { label: '已通过', value: 'approved' }, { label: '已驳回', value: 'rejected' }, { label: '全部', value: 'all' }];
const claimActions: AdminRowAction[] = [
  { label: '通过', action: 'sponsor-claim-review-v2', when: (row) => row.status === 'pending', payload: (row) => ({ id: row.id, action: 'approve', confirmed_amount: Number(row.claimed_amount ?? 0), payment_time: new Date().toISOString(), note: '后台核对通过' }), confirm: (row) => `确认通过 ${String(row.name || '')} 的赞助申报，金额 ${String(row.claimed_amount ?? 0)} 元？` },
  { label: '驳回', action: 'sponsor-claim-review-v2', dangerous: true, when: (row) => row.status === 'pending', payload: (row) => ({ id: row.id, action: 'reject', note: '后台驳回' }), confirm: '确认驳回这条赞助申报？' },
  { label: '重开', action: 'sponsor-claim-reopen', dangerous: true, when: (row) => row.status !== 'pending', payload: (row) => ({ id: row.id, reason: '后台重开' }), confirm: '确认重开这条赞助申报？' },
];
const entryActions: AdminRowAction[] = [
  { label: (row) => row.hidden ? '显示' : '隐藏', action: 'sponsor-entry-update', payload: (row) => ({ id: row.id, hidden: !row.hidden }), confirm: (row) => row.hidden ? '确认在赞助榜显示该条目？' : '确认隐藏该赞助榜条目？' },
];
const views: AdminViewSpec[] = [
  { label: '赞助申报', action: 'sponsor-claims-v2', detailAction: 'sponsor-claim-detail', statusOptions: claimStatus, rowActions: claimActions },
  { label: '赞助榜条目', action: 'sponsor-entries', detailAction: 'sponsor-entry-detail', rowActions: entryActions },
];
const actions: AdminActionSpec[] = [
  { label: '核对通过', action: 'sponsor-claim-review-v2', defaults: { id: '', action: 'approve', confirmed_amount: 0, payment_time: '', note: '' } },
  { label: '申报驳回', action: 'sponsor-claim-review-v2', defaults: { id: '', action: 'reject', note: '' }, dangerous: true },
  { label: '重开申报', action: 'sponsor-claim-reopen', defaults: { id: '', reason: '' }, dangerous: true },
  { label: '更新榜单条目', action: 'sponsor-entry-update', defaults: { id: '', name: '', amount_yuan: 0, note: '', anonymous: false, hidden: false } },
];
</script>
