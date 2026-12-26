<template>
  <section class="tools">
    <header class="head">
      <div><h2>导出与运营工具</h2><p>导出使用 POST 下载；批处理先预览逐项对象；质量检查默认只读，修复须先 dry-run。</p></div>
      <el-button :icon="Refresh" :loading="loading" @click="quality">刷新质量检查</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon />
    <div class="grid">
      <el-card shadow="never">
        <template #header>筛选导出</template>
        <el-form label-width="100px">
          <el-form-item label="数据域">
            <el-select v-model="exportDomain" style="width: 100%">
              <el-option v-for="d in domains" :key="d.value" :value="d.value" :label="d.label" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="exportDomain === 'content'" label="内容子域">
            <el-select v-model="contentDomain" clearable style="width: 100%">
              <el-option v-for="d in contentDomainOptions" :key="d.value" :value="d.value" :label="d.label" />
            </el-select>
          </el-form-item>
          <el-form-item label="格式">
            <el-radio-group v-model="format">
              <el-radio-button label="csv">CSV</el-radio-button>
              <el-radio-button label="json">JSON</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="关键字 q"><el-input v-model="filters.q" clearable /></el-form-item>
          <el-form-item label="状态 status"><el-input v-model="filters.status" clearable /></el-form-item>
          <el-form-item label="开始日期"><el-date-picker v-model="filters.from" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
          <el-form-item label="结束日期"><el-date-picker v-model="filters.to" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
          <el-button type="primary" :loading="exporting" @click="exportData">POST 下载</el-button>
        </el-form>
      </el-card>
      <el-card shadow="never">
        <template #header>批量操作（逐项结果）</template>
        <el-form label-width="90px">
          <el-form-item label="动作">
            <el-select v-model="batchAction" style="width: 100%" @change="onBatchActionChange">
              <el-option v-for="a in batchActions" :key="a.value" :value="a.value" :label="a.label" />
            </el-select>
          </el-form-item>
          <el-form-item label="对象类型">
            <el-select v-model="batchDomain" style="width: 100%">
              <el-option v-for="d in batchDomainOptions" :key="d.value" :value="d.value" :label="d.label" />
            </el-select>
          </el-form-item>
          <el-form-item label="对象 ID">
            <div class="batch-ids"><el-input v-model="batchIdInput" placeholder="输入一个 ID 后点添加" @keyup.enter="addBatchId" /><el-button @click="addBatchId">添加</el-button></div>
            <el-input v-model="batchText" type="textarea" :rows="3" placeholder="也可以批量粘贴 ID，每行一个或用逗号分隔" />
            <div class="batch-hint">已识别 {{ parsedIdCount }} 条；示例：123、456、789。当前类型：{{ batchDomainLabel }}</div>
            <div v-if="batchIds.length" class="batch-chips"><el-tag v-for="id in batchIds" :key="id" closable @close="removeBatchId(id)">{{ id }}</el-tag></div>
          </el-form-item>
          <el-form-item label="操作理由">
            <el-input v-model="reason" type="textarea" :rows="2" />
          </el-form-item>
          <el-button :loading="batchLoading" @click="preview">预览影响</el-button>
          <el-button type="danger" :loading="batchLoading" @click="execute">确认执行</el-button>
        </el-form>
      </el-card>
    </div>
    <el-card shadow="never" class="quality">
      <template #header>
        <div class="quality-head">
          <span>质量检查与修复</span>
          <small>{{ qualityData ? `生成时间 ${formatTime(qualityData.generated_at)}` : '尚未加载' }}</small>
        </div>
      </template>
      <div class="toolbar">
        <el-button type="primary" :loading="loading" @click="quality">运行只读检查</el-button>
        <el-select v-model="check" placeholder="可修复检查项" style="width: 280px">
          <el-option v-for="c in fixableChecks" :key="c.value" :value="c.value" :label="c.label" />
        </el-select>
        <el-input v-model="fixReason" placeholder="修复理由（正式修复必填）" style="width: 260px" />
        <el-button type="warning" :loading="fixing" @click="fix(true)">dry-run 预览</el-button>
        <el-button type="danger" :loading="fixing" @click="fix(false)">确认执行修复</el-button>
      </div>
      <el-empty v-if="!loading && !qualityData" description="暂无质量检查结果" />
      <div v-for="item in qualityData?.checks || []" :key="item.key" class="check-block">
        <div class="check-head">
          <strong>{{ item.label || item.key }}</strong>
          <el-tag :type="item.error ? 'danger' : item.count ? 'warning' : 'success'">{{ item.error ? '查询失败' : `${item.count ?? 0} 条` }}</el-tag>
          <el-tag v-if="item.severity" type="info">{{ item.severity }}</el-tag>
          <el-tag v-if="fixableKeys.includes(item.key)" type="primary">可修复</el-tag>
          <small>{{ item.key }}</small>
        </div>
        <el-alert v-if="item.error" :title="`检查失败：${item.error}`" type="error" :closable="false" />
        <p v-if="item.note" class="note">{{ item.note }}</p>
        <el-table v-if="item.items?.length" :data="item.items" size="small" border>
          <el-table-column v-for="key in itemColumns(item.items)" :key="key" :prop="key" :label="key" min-width="140" show-overflow-tooltip>
            <template #default="scope">{{ cell(scope.row[key]) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-else-if="!item.error && item.count === 0" description="无异常" :image-size="48" />
      </div>
    </el-card>
    <el-dialog v-model="resultVisible" title="操作结果" width="min(780px,94vw)">
      <el-alert v-if="resultError" :title="resultError" type="error" show-icon />
      <el-table v-if="resultRows.length" :data="resultRows" border size="small">
        <el-table-column v-for="key in resultColumns" :key="key" :prop="key" :label="key" min-width="140" show-overflow-tooltip>
          <template #default="scope">{{ cell(scope.row[key]) }}</template>
        </el-table-column>
      </el-table>
      <pre v-if="resultText" class="result-json">{{ resultText }}</pre>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Refresh } from '@element-plus/icons-vue';
import { adminExport, adminPost, type AdminActionPayloads, type AdminRow } from '@/api/admin';

type BatchItem = { domain: string; id: string | number };
type QualityCheck = { key: string; label: string; count: number | null; items: AdminRow[]; severity?: string; error?: string; note?: string };
type QualityResult = { generated_at: string; checks: QualityCheck[] };

const domains = [
  { value: 'users', label: '用户' },
  { value: 'airports', label: '机场' },
  { value: 'airport-comments', label: '机场评价' },
  { value: 'sponsors', label: '赞助申报' },
  { value: 'audit', label: '审计日志' },
  { value: 'diagnostics-summary', label: '诊断聚合' },
  { value: 'content', label: '内容' },
];
const contentDomainOptions = [
  { value: 'comments', label: '评论' }, { value: 'posts', label: '帖子' }, { value: 'post_comments', label: '帖子回复' },
  { value: 'plans', label: '用户方案' }, { value: 'shared_plan_comments', label: '分享方案评论' },
];
const batchActions = [
  { value: 'content-hide', label: '隐藏内容' }, { value: 'content-restore', label: '恢复内容' },
  { value: 'shared-plan-hide', label: '隐藏分享方案' }, { value: 'shared-plan-restore', label: '恢复分享方案' },
  { value: 'airport-approve', label: '通过机场' }, { value: 'airport-unapprove', label: '取消机场通过' },
];
const batchDomainOptions = [
  { value: 'comments', label: '评论' }, { value: 'posts', label: '帖子' }, { value: 'post_comments', label: '帖子回复' },
  { value: 'plans', label: '用户方案' }, { value: 'shared_plan_comments', label: '分享方案评论' }, { value: 'shared_plans', label: '分享方案' }, { value: 'airports', label: '机场' },
];
const fixableChecks = [
  { value: 'sponsor_claim_missing_entry', label: '已批准赞助申报缺少榜单条目' },
  { value: 'shared_plan_orphan_comment', label: '孤立分享方案评论' },
];
const fixableKeys = fixableChecks.map((item) => item.value);

const exportDomain = ref('content');
const contentDomain = ref('');
const format = ref<'csv' | 'json'>('csv');
const filters = ref({ q: '', status: '', from: '', to: '' });
const batchAction = ref(batchActions[0].value);
const batchDomain = ref(batchDomainOptions[0].value);
const batchIdInput = ref('');
const batchIds = ref<string[]>([]);
const batchText = ref('');
const reason = ref('');
const parsedIds = computed(() => Array.from(new Set([...batchIds.value, batchIdInput.value.trim(), ...batchText.value.split(/[\s,，;；]+/).map((value) => value.trim()).filter(Boolean)])));
const parsedIdCount = computed(() => parsedIds.value.length);
const batchDomainLabel = computed(() => batchDomainOptions.find((item) => item.value === batchDomain.value)?.label || batchDomain.value);
function addBatchId() { const value = batchIdInput.value.trim(); if (!value) return; if (!batchIds.value.includes(value)) batchIds.value.push(value); batchIdInput.value = ''; }
function removeBatchId(id: string) { batchIds.value = batchIds.value.filter((item) => item !== id); }
function onBatchActionChange(action?: string) {
  const value = String(action || '');
  if (value.startsWith('airport-')) batchDomain.value = 'airports';
  else if (value.startsWith('shared-plan-')) batchDomain.value = 'shared_plans';
  else if (batchDomain.value === 'airports' || batchDomain.value === 'shared_plans') batchDomain.value = 'comments';
}
const fixReason = ref('');
const check = ref(fixableChecks[0].value);
const loading = ref(false);
const exporting = ref(false);
const batchLoading = ref(false);
const fixing = ref(false);
const error = ref('');
const qualityData = ref<QualityResult | null>(null);
const resultVisible = ref(false);
const resultText = ref('');
const resultError = ref('');
const resultRows = ref<AdminRow[]>([]);
const resultColumns = computed(() => (resultRows.value[0] ? Object.keys(resultRows.value[0]) : []));

function formatTime(value: unknown) { return value ? new Date(String(value)).toLocaleString('zh-CN', { hour12: false }) : '—'; }
function cell(value: unknown) { return value == null ? '—' : typeof value === 'object' ? JSON.stringify(value) : String(value); }
function itemColumns(items: AdminRow[]) { return items[0] ? Object.keys(items[0]) : []; }

function parseBatchItems(): BatchItem[] | null {
  const ids = parsedIds.value;
  if (!ids.length) { ElMessage.warning('请至少添加或粘贴一条对象 ID'); return null; }
  return ids.map((id) => ({ domain: batchDomain.value, id }));
}

async function exportData() {
  exporting.value = true;
  try {
    const payload: AdminActionPayloads['tools-export'] = { domain: exportDomain.value, format: format.value };
    for (const [key, value] of Object.entries(filters.value)) if (value) payload[key] = value;
    if (exportDomain.value === 'content' && contentDomain.value) payload.content_domain = contentDomain.value;
    await adminExport(payload);
    ElMessage.success('导出下载已开始');
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '导出失败'); }
  finally { exporting.value = false; }
}

function showResult(value: unknown, rows: AdminRow[] = []) {
  resultRows.value = rows;
  resultText.value = JSON.stringify(value, null, 2);
  resultError.value = '';
  resultVisible.value = true;
}

async function preview() {
  const items = parseBatchItems(); if (!items) return;
  batchLoading.value = true;
  try {
    const r = await adminPost<{ ok: boolean; items?: AdminRow[] }>('tools-batch-preview', { action: batchAction.value, items });
    showResult(r, Array.isArray(r.items) ? r.items : []);
  } catch (e) { resultError.value = e instanceof Error ? e.message : '预览失败'; resultText.value = ''; resultRows.value = []; resultVisible.value = true; }
  finally { batchLoading.value = false; }
}

async function execute() {
  const items = parseBatchItems(); if (!items) return;
  if (!reason.value.trim()) { ElMessage.warning('批量执行必须填写操作理由'); return; }
  try { await ElMessageBox.confirm(`即将执行 ${items.length} 项 ${batchActions.find((item) => item.value === batchAction.value)?.label || batchAction.value}，请先核对逐项预览。`, '确认批量操作', { type: 'warning' }); }
  catch { return; }
  batchLoading.value = true;
  try {
    const r = await adminPost<{ ok: boolean; results?: AdminRow[]; counts?: { total: number; succeeded: number; failed: number } }>('tools-batch', { action: batchAction.value, items, reason: reason.value.trim() });
    showResult(r, Array.isArray(r.results) ? r.results : []);
    if (r.ok === true) ElMessage.success('批量操作全部成功');
    else ElMessage.warning(`批量操作部分完成：${r.counts?.succeeded ?? 0} 成功 / ${r.counts?.failed ?? 0} 失败`);
  } catch (e) { resultError.value = e instanceof Error ? e.message : '批量操作失败'; resultText.value = ''; resultRows.value = []; resultVisible.value = true; ElMessage.error(resultError.value); }
  finally { batchLoading.value = false; }
}

async function quality() {
  loading.value = true; error.value = '';
  try {
    const r = await adminPost<QualityResult>('tools-quality', {});
    qualityData.value = r && Array.isArray(r.checks) ? r : { generated_at: '', checks: [] };
  } catch (e) { error.value = e instanceof Error ? e.message : '质量检查失败'; ElMessage.error(error.value); }
  finally { loading.value = false; }
}

async function fix(dryRun: boolean) {
  if (!check.value) { ElMessage.warning('请选择检查项'); return; }
  if (!dryRun && !fixReason.value.trim()) { ElMessage.warning('执行修复需要填写理由'); return; }
  try { await ElMessageBox.confirm(dryRun ? '将预览修复，不写入数据。' : '将写入质量修复结果。', '质量修复确认', { type: 'warning' }); }
  catch { return; }
  fixing.value = true;
  try {
    const r = await adminPost<{ ok: boolean; dry_run?: boolean; items?: AdminRow[] }>('tools-quality-fix', { check: check.value, dry_run: dryRun, reason: fixReason.value.trim() || undefined });
    showResult(r, Array.isArray(r.items) ? r.items : []);
    ElMessage.success(dryRun ? 'dry-run 预览已完成' : '修复操作已返回');
    if (!dryRun) await quality();
  } catch (e) { resultError.value = e instanceof Error ? e.message : '修复请求失败'; resultText.value = ''; resultRows.value = []; resultVisible.value = true; ElMessage.error(resultError.value); }
  finally { fixing.value = false; }
}
</script>

<style scoped>
.tools { padding: 14px 8px; }
.head { display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.head h2 { margin: 0; }
.head p { color: var(--el-text-color-secondary); }
.grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin: 12px 0; }
.toolbar { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; }
.batch-ids { display: flex; gap: 8px; width: 100%; }
.batch-ids .el-input { flex: 1; }
.batch-hint { margin-top: 6px; color: var(--el-text-color-secondary); font-size: 12px; }
.batch-chips { display: flex; gap: 6px; flex-wrap: wrap; margin-top: 6px; }
.quality-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.quality-head small { color: var(--el-text-color-secondary); }
.check-block { border: 1px solid var(--el-border-color-lighter); border-radius: 6px; padding: 10px; margin-bottom: 10px; }
.check-head { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-bottom: 8px; }
.check-head small { color: var(--el-text-color-secondary); margin-left: auto; }
.note { color: var(--el-text-color-secondary); font-size: 12px; margin: 0 0 8px; }
.result-json { white-space: pre-wrap; overflow-wrap: anywhere; max-height: 55vh; overflow: auto; }
@media (max-width: 760px) { .grid { grid-template-columns: 1fr; } }
</style>
