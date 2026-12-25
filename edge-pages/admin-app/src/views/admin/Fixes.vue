<template><AdminWorkbench title="社区修正审核" subtitle="描述、级别、级别选票与软件包修正分别按真实域筛选和审核；理由跟随操作" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const fixStatus = [{ label: '待处理', value: 'pending' }, { label: '已通过', value: 'approved' }, { label: '已驳回', value: 'rejected' }, { label: '全部', value: 'all' }];
const views: AdminViewSpec[] = [
  { label: '描述修正', action: 'fixes-description', defaults: { domain: 'description' }, statusOptions: fixStatus },
  { label: '级别修正', action: 'fixes-level', defaults: { domain: 'level' }, statusOptions: fixStatus },
  { label: '级别选票', action: 'fixes-level-ballots', defaults: { domain: 'level' } },
  { label: '包新增', action: 'fixes-packages', defaults: { domain: 'package' }, statusOptions: fixStatus },
];
const actions: AdminActionSpec[] = [
  { label: '描述通过', action: 'fix-review', defaults: { domain: 'description', id: '', action: 'approve' } },
  { label: '级别通过', action: 'fix-review', defaults: { domain: 'level', id: '', action: 'approve' } },
  { label: '包新增通过', action: 'fix-review', defaults: { domain: 'package', id: '', action: 'approve' } },
  { label: '驳回', action: 'fix-review', defaults: { domain: 'description', id: '', action: 'reject', reason: '' }, dangerous: true },
  { label: '重开', action: 'fix-review', defaults: { domain: 'description', id: '', action: 'reopen', reason: '' }, dangerous: true },
];
</script>
