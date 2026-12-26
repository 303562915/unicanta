<template>
  <div class="diag-page">
    <el-card shadow="never" class="summary-card">
      <template #header>
        <div class="summary-head">
          <span>诊断摘要</span>
          <div class="summary-tools">
            <el-select v-model="summaryDomain" clearable placeholder="全部域" style="width: 140px" @change="loadSummary">
              <el-option v-for="d in domainOptions" :key="d.value" :value="d.value" :label="d.label" />
            </el-select>
            <el-date-picker v-model="summaryRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" @change="loadSummary" />
            <el-button :loading="summaryLoading" @click="loadSummary">刷新摘要</el-button>
          </div>
        </div>
      </template>
      <el-alert v-if="summaryError" :title="summaryError" type="error" show-icon />
      <div v-if="summaryData" class="summary-grid">
        <div v-for="(item, key) in summaryData.domains" :key="key" class="summary-item">
          <div class="summary-title"><strong>{{ labelOf(String(key)) }}</strong><el-tag :type="item.available ? 'success' : 'danger'">{{ item.available ? `${item.total ?? 0} 条` : '不可用' }}</el-tag></div>
          <small v-if="summaryData.generated_at">生成于 {{ time(summaryData.generated_at) }}</small>
          <div v-if="item.available" class="summary-groups">
            <div v-for="group in groupList(item)" :key="group.label" class="group-line">
              <span>{{ group.label }}</span>
              <span class="group-values">{{ group.values.map((v) => `${v.value ?? '—'}×${v.total}`).join('、') || '—' }}</span>
            </div>
          </div>
        </div>
      </div>
      <el-empty v-else-if="!summaryLoading" description="暂无摘要" :image-size="48" />
    </el-card>
    <AdminWorkbench
      title="诊断明细"
      subtitle="按报告域、关键字、状态与时间检索；详情和内部处理备注独立呈现，不改上报原文"
      :views="views"
      :actions="actions"
    />
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import { adminPost, type AdminActionSpec, type AdminRowAction, type AdminViewSpec } from '@/api/admin';

type SummaryGroup = { value?: string | number | null; total?: number };
type SummaryDomain = { available?: boolean; total?: number; outcome?: SummaryGroup[]; error_code?: SummaryGroup[]; stage?: SummaryGroup[]; canta_version?: SummaryGroup[]; model?: SummaryGroup[] };
type SummaryResponse = { generated_at?: string; range?: { from?: string | null; to?: string | null }; domains?: Record<string, SummaryDomain> };

const domainOptions = [
  { value: 'update', label: '更新报告' }, { value: 'crash', label: '崩溃报告' }, { value: 'tweak', label: '调试报告' },
  { value: 'operation', label: '操作失败' }, { value: 'telemetry', label: '遥测事件' },
];
const diagStatus = [
  { label: '待处理', value: 'open' }, { label: '处理中', value: 'processing' },
  { label: '已解决', value: 'resolved' }, { label: '已忽略', value: 'ignored' }, { label: '全部', value: 'all' },
];
const diagRowActions = (domain: string): AdminRowAction[] => [
  { label: '解决', action: 'diagnostics-note-save', when: (row) => row.status !== 'resolved', payload: (row) => ({ domain, id: row.id, status: 'resolved', note: '后台处理完成' }), confirm: '确认标记为已解决？' },
  { label: '忽略', action: 'diagnostics-note-save', dangerous: true, when: (row) => row.status !== 'ignored', payload: (row) => ({ domain, id: row.id, status: 'ignored', note: '后台忽略' }), confirm: '确认忽略该报告？' },
];
const views: AdminViewSpec[] = [
  { label: '更新报告', action: 'diagnostics-list', defaults: { domain: 'update' }, detailAction: 'diagnostics-detail', statusOptions: diagStatus, rowActions: diagRowActions('update') },
  { label: '崩溃报告', action: 'diagnostics-list', defaults: { domain: 'crash' }, detailAction: 'diagnostics-detail', statusOptions: diagStatus, rowActions: diagRowActions('crash') },
  { label: '调试报告', action: 'diagnostics-list', defaults: { domain: 'tweak' }, detailAction: 'diagnostics-detail', statusOptions: diagStatus, rowActions: diagRowActions('tweak') },
  { label: '操作失败', action: 'diagnostics-list', defaults: { domain: 'operation' }, detailAction: 'diagnostics-detail', statusOptions: diagStatus, rowActions: diagRowActions('operation') },
  { label: '遥测事件', action: 'diagnostics-list', defaults: { domain: 'telemetry' }, detailAction: 'diagnostics-detail', statusOptions: diagStatus, rowActions: diagRowActions('telemetry') },
];
const actions: AdminActionSpec[] = [
  { label: '更新状态与内部备注', action: 'diagnostics-note-save', defaults: { domain: 'update', id: '', status: 'open', note: '后台处理' }, dangerous: true },
  { label: '读取诊断摘要 JSON', action: 'diagnostics-summary', defaults: {}, readOnly: true },
];
const summaryDomain = ref(''), summaryRange = ref<string[] | null>(null);
const summaryLoading = ref(false), summaryError = ref(''), summaryData = ref<SummaryResponse | null>(null);

function labelOf(key: string) { return domainOptions.find((d) => d.value === key)?.label || key; }
function time(value?: string) { return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'; }
function groupList(item: SummaryDomain) {
  const groups: Array<{ label: string; values: SummaryGroup[] }> = [
    { label: '结果', values: item.outcome || [] }, { label: '错误码', values: item.error_code || [] },
    { label: '阶段', values: item.stage || [] }, { label: '版本', values: item.canta_version || [] }, { label: '机型', values: item.model || [] },
  ];
  return groups.filter((g) => g.values.length);
}
async function loadSummary() {
  summaryLoading.value = true; summaryError.value = '';
  try {
    const payload: Record<string, unknown> = {};
    if (summaryDomain.value) payload.domain = summaryDomain.value;
    if (summaryRange.value?.[0]) payload.from = summaryRange.value[0];
    if (summaryRange.value?.[1]) payload.to = summaryRange.value[1];
    summaryData.value = await adminPost<SummaryResponse>('diagnostics-summary', payload);
  } catch (e) { summaryError.value = e instanceof Error ? e.message : '摘要读取失败'; ElMessage.error(summaryError.value); }
  finally { summaryLoading.value = false; }
}
onMounted(() => void loadSummary());
</script>

<style scoped>
.diag-page { padding: 0 8px; }
.summary-card { margin-top: 12px; }
.summary-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.summary-tools { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
.summary-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 10px; }
.summary-item { border: 1px solid var(--el-border-color-lighter); border-radius: 6px; padding: 10px; }
.summary-title { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.summary-item small { color: var(--el-text-color-secondary); }
.summary-groups { margin-top: 8px; }
.group-line { display: flex; gap: 8px; font-size: 12px; margin: 3px 0; }
.group-line > span:first-child { flex: 0 0 48px; color: var(--el-text-color-secondary); }
.group-values { overflow-wrap: anywhere; }
</style>
