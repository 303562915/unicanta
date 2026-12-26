<template><AdminWorkbench title="内容审核" subtitle="按内容域、关键字、状态与时间筛选分页；隐藏与恢复填写理由并确认" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const visibleStatus = [{ label: '可见', value: 'visible' }, { label: '已隐藏', value: 'hidden' }, { label: '全部', value: 'all' }];
const localSources = [{ label: '本地', value: 'local' }, { label: '快照', value: 'snapshot' }];
const commentSources = [{ label: '本地', value: 'local' }, { label: '影子', value: 'shadow' }];
const sourceFilter = (options: Array<{ label: string; value: string }>) => [{ key: 'source', label: '来源', options }];
const views: AdminViewSpec[] = [
  { label: '评论', action: 'content-list', defaults: { domain: 'comments' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(commentSources) },
  { label: '帖子', action: 'content-list', defaults: { domain: 'posts' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources) },
  { label: '帖子回复', action: 'content-list', defaults: { domain: 'post_comments' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources) },
  { label: '用户方案', action: 'content-list', defaults: { domain: 'plans' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources) },
  { label: '分享方案评论', action: 'content-list', defaults: { domain: 'shared_plan_comments' }, detailAction: 'content-detail', statusOptions: visibleStatus },
  { label: '分享方案', action: 'content-list', defaults: { domain: 'shared_plans' }, detailAction: 'content-detail', statusOptions: visibleStatus, extraFilters: sourceFilter(localSources) },
];
const actions: AdminActionSpec[] = [
  { label: '隐藏内容', action: 'content-moderate', defaults: { domain: 'comments', id: '', hidden: true, reason: '' }, dangerous: true },
  { label: '恢复内容', action: 'content-moderate', defaults: { domain: 'comments', id: '', hidden: false, reason: '' }, dangerous: true },
  { label: '读取内容上下文', action: 'content-context', defaults: { domain: 'comments', id: '' }, readOnly: true },
];
</script>
