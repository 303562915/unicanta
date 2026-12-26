<template><AdminWorkbench title="内容审核" subtitle="按内容域、关键字、状态与时间筛选分页；表格里可直接隐藏/恢复，其他操作选中行后填表" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const visibleStatus = [{ label: '可见', value: 'visible' }, { label: '已隐藏', value: 'hidden' }, { label: '全部', value: 'all' }];
const localSources = [{ label: '本地', value: 'local' }, { label: '快照', value: 'snapshot' }];
const commentSources = [{ label: '本地', value: 'local' }, { label: '影子', value: 'shadow' }];
const authorFilter = { key: 'author_id', label: '作者ID', placeholder: '用户ID（可清除）' };
const sourceFilter = (options: Array<{ label: string; value: string }>) => [{ key: 'source', label: '来源', options }, authorFilter];
const contentRowActions = (domain: string): AdminRowAction[] => [
  {
    label: (row) => row.hidden ? '恢复' : '隐藏',
    action: 'content-moderate',
    dangerous: true,
    payload: (row) => ({ domain, id: row.id, hidden: !row.hidden, reason: row.hidden ? '后台恢复内容' : '后台隐藏内容', ...(row.source ? { source: row.source } : {}) }),
    confirm: (row) => row.hidden ? '确认恢复这条内容？' : '确认隐藏这条内容？',
  },
];
const views: AdminViewSpec[] = [
  { label: '评论', action: 'content-list', defaults: { domain: 'comments' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(commentSources), rowActions: contentRowActions('comments') },
  { label: '帖子', action: 'content-list', defaults: { domain: 'posts' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources), rowActions: contentRowActions('posts') },
  { label: '帖子回复', action: 'content-list', defaults: { domain: 'post_comments' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources), rowActions: contentRowActions('post_comments') },
  { label: '用户方案', action: 'content-list', defaults: { domain: 'plans' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources), rowActions: contentRowActions('plans') },
  { label: '分享方案评论', action: 'content-list', defaults: { domain: 'shared_plan_comments' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: [authorFilter], rowActions: contentRowActions('shared_plan_comments') },
  { label: '分享方案', action: 'content-list', defaults: { domain: 'shared_plans' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources), rowActions: contentRowActions('shared_plans') },
];
const actions: AdminActionSpec[] = [
  { label: '隐藏内容', action: 'content-moderate', defaults: { domain: 'comments', id: '', hidden: true, reason: '' }, dangerous: true },
  { label: '恢复内容', action: 'content-moderate', defaults: { domain: 'comments', id: '', hidden: false, reason: '' }, dangerous: true },
  { label: '读取内容上下文', action: 'content-context', defaults: { domain: 'comments', id: '' }, readOnly: true },
];
</script>
