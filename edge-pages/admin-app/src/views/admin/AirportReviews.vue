<template><AdminWorkbench title="机场评价审核" subtitle="表格里可直接恢复公开、设为仅作者可见或软隐藏；支持按机场、类别、来源、作者、可见状态与时间筛选" :views="views" :actions="actions" /></template>
<script setup lang="ts">
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from '@/api/admin';
const visibility = [{ label: '全部', value: 'all' }, { label: '公开', value: 'visible' }, { label: '仅作者可见', value: 'author_only' }, { label: '已隐藏', value: 'hidden' }];
const kinds = [{ label: '机场', value: 'airport' }, { label: '自建', value: 'self' }, { label: '住宅', value: 'residential' }];
const sources = [{ label: 'Edge', value: 'edge' }, { label: 'Supabase 影子', value: 'supabase' }];
const reviewActions: AdminRowAction[] = [
  { label: '恢复公开', action: 'airport-comment-visibility-v2', dangerous: true, when: (row) => Boolean(row.hidden) || Boolean(row.author_only), payload: (row) => ({ id: row.id, visibility: 'public', reason: '后台恢复公开' }), confirm: '确认把这条评价恢复公开？' },
  { label: '仅作者可见', action: 'airport-comment-visibility-v2', dangerous: true, when: (row) => !row.hidden && !row.author_only, payload: (row) => ({ id: row.id, visibility: 'author_only', reason: '后台设为仅作者可见' }), confirm: '确认设为仅作者可见？' },
  { label: '软隐藏', action: 'airport-comment-visibility-v2', dangerous: true, when: (row) => !row.hidden, payload: (row) => ({ id: row.id, visibility: 'hidden', reason: '后台隐藏评价' }), confirm: '确认隐藏这条评价？' },
];
const views: AdminViewSpec[] = [
  {
    label: '机场评价', action: 'airport-comments-v2', detailAction: 'airport-comment-detail', statusOptions: visibility, rowActions: reviewActions,
    extraFilters: [
      { key: 'airport_id', label: '机场 ID', placeholder: '机场 ID' },
      { key: 'kind', label: '机场类别', options: kinds },
      { key: 'source', label: '来源', options: sources },
      { key: 'author', label: '作者', placeholder: '作者名' },
      { key: 'author_id', label: '作者 ID', placeholder: '用户 ID' },
    ],
  },
  { label: '按机场汇总', action: 'airport-review-airports-v2', extraFilters: [{ key: 'kind', label: '机场类别', options: kinds }] },
];
const actions: AdminActionSpec[] = [
  { label: '设为仅作者可见', action: 'airport-comment-visibility-v2', defaults: { id: '', visibility: 'author_only', reason: '后台设为仅作者可见' }, dangerous: true },
  { label: '恢复公开', action: 'airport-comment-visibility-v2', defaults: { id: '', visibility: 'public', reason: '后台恢复公开' }, dangerous: true },
  { label: '软隐藏', action: 'airport-comment-visibility-v2', defaults: { id: '', visibility: 'hidden', reason: '违规内容' }, dangerous: true },
  { label: '查看处理历史', action: 'airport-comment-history', defaults: { id: '' }, readOnly: true },
];
</script>
