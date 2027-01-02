<template><AdminWorkbench title="社区修正审核" subtitle="描述、级别、软件包修正表格里可直接通过/驳回/重开；其他操作只需选中行后填表" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const fixStatus = [{ label: '待处理', value: 'pending' }, { label: '已通过', value: 'approved' }, { label: '已驳回', value: 'rejected' }, { label: '全部', value: 'all' }];
const fixActions = (domain: string): AdminRowAction[] => [
  { label: '通过', action: 'fix-review', when: (row) => row.review_status !== 'approved', payload: (row) => ({ domain, id: row.id, action: 'approve', reason: '后台审核通过' }), confirm: '确认通过这条修正？' },
  { label: '驳回', action: 'fix-review', dangerous: true, when: (row) => row.review_status !== 'rejected', payload: (row) => ({ domain, id: row.id, action: 'reject', reason: '后台审核驳回' }), confirm: '确认驳回这条修正？' },
  { label: '重开', action: 'fix-review', dangerous: true, when: (row) => row.review_status !== 'pending', payload: (row) => ({ domain, id: row.id, action: 'reopen', reason: '后台重开' }), confirm: '确认重开这条修正？' },
  {
    label: '授予维护者',
    action: 'user-title-grant',
    when: (row) => /^[1-9][0-9]{0,19}$/.test(String(row.author_id ?? '')),
    payload: (row) => ({ user_id: row.author_id, title: 'staff' }),
    confirm: (row) => `给修正提交者 ${row.author || row.author_id} 授予「维护者」称号？`,
  },
];
const views: AdminViewSpec[] = [
  { label: '描述修正', action: 'fixes-description', defaults: { domain: 'description' }, statusOptions: fixStatus, rowActions: fixActions('description') },
  { label: '级别修正', action: 'fixes-level', defaults: { domain: 'level' }, statusOptions: fixStatus, rowActions: fixActions('level') },
  { label: '级别选票', action: 'fixes-level-ballots', defaults: { domain: 'level' } },
  { label: '包新增', action: 'fixes-packages', defaults: { domain: 'package' }, statusOptions: fixStatus, rowActions: fixActions('package') },
];
const actions: AdminActionSpec[] = [
  { label: '描述通过', action: 'fix-review', defaults: { domain: 'description', id: '', action: 'approve', reason: '后台审核通过' } },
  { label: '级别通过', action: 'fix-review', defaults: { domain: 'level', id: '', action: 'approve', reason: '后台审核通过' } },
  { label: '包新增通过', action: 'fix-review', defaults: { domain: 'package', id: '', action: 'approve', reason: '后台审核通过' } },
  { label: '驳回', action: 'fix-review', defaults: { domain: 'description', id: '', action: 'reject', reason: '不实信息' }, dangerous: true },
  { label: '重开', action: 'fix-review', defaults: { domain: 'description', id: '', action: 'reopen', reason: '后台重开' }, dangerous: true },
];
</script>
