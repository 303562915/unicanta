<template><AdminWorkbench title="机场评价审核" subtitle="按机场、类别、来源、作者、可见状态与时间筛选分页；区分公开、仅作者可见与已隐藏，处理附理由并审计" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminViewSpec } from '@/api/admin';
const visibility = [{ label: '全部', value: 'all' }, { label: '公开', value: 'visible' }, { label: '仅作者可见', value: 'author_only' }, { label: '已隐藏', value: 'hidden' }];
const kinds = [{ label: '机场', value: 'airport' }, { label: '自建', value: 'self' }, { label: '住宅', value: 'residential' }];
const sources = [{ label: 'Edge', value: 'edge' }, { label: 'Supabase 影子', value: 'supabase' }];
const views: AdminViewSpec[] = [
  {
    label: '机场评价', action: 'airport-comments-v2', detailAction: 'airport-comment-detail', statusOptions: visibility,
    extraFilters: [
      { key: 'airport_id', label: '机场 ID', placeholder: '机场 ID' },
      { key: 'kind', label: '机场类别', options: kinds },
      { key: 'source', label: '来源', options: sources },
      { key: 'author', label: '作者', placeholder: '作者名' },
    ],
  },
  { label: '按机场汇总', action: 'airport-review-airports-v2', extraFilters: [{ key: 'kind', label: '机场类别', options: kinds }] },
];
const actions: AdminActionSpec[] = [
  { label: '设为仅作者可见', action: 'airport-comment-visibility-v2', defaults: { id: '', visibility: 'author_only', reason: '' }, dangerous: true },
  { label: '恢复公开', action: 'airport-comment-visibility-v2', defaults: { id: '', visibility: 'public', reason: '' }, dangerous: true },
  { label: '软隐藏', action: 'airport-comment-visibility-v2', defaults: { id: '', visibility: 'hidden', reason: '' }, dangerous: true },
  { label: '查看处理历史', action: 'airport-comment-history', defaults: { id: '' }, readOnly: true },
];
</script>
