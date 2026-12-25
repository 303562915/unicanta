<template><AdminWorkbench title="赞助审核与榜单" subtitle="查询申报、查看申报详情、审核或重开，并维护公开赞助条目" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const claimStatus = [{ label: '待核对', value: 'pending' }, { label: '已通过', value: 'approved' }, { label: '已驳回', value: 'rejected' }, { label: '全部', value: 'all' }];
const views: AdminViewSpec[] = [
  { label: '赞助申报', action: 'sponsor-claims-v2', detailAction: 'sponsor-claim-detail', statusOptions: claimStatus },
  { label: '赞助榜条目', action: 'sponsor-entries', detailAction: 'sponsor-entry-detail' },
];
const actions: AdminActionSpec[] = [
  { label: '核对通过', action: 'sponsor-claim-review-v2', defaults: { id: '', action: 'approve', confirmed_amount: 0, payment_time: '', note: '' } },
  { label: '申报驳回', action: 'sponsor-claim-review-v2', defaults: { id: '', action: 'reject', note: '' }, dangerous: true },
  { label: '重开申报', action: 'sponsor-claim-reopen', defaults: { id: '', reason: '' }, dangerous: true },
  { label: '更新榜单条目', action: 'sponsor-entry-update', defaults: { id: '', name: '', amount_yuan: 0, note: '', anonymous: false, hidden: false } },
];
</script>
