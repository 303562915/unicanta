<template>
  <section class="admin-workbench">
    <header class="page-head">
      <div><h2>{{ title }}</h2><p>{{ subtitle }}</p></div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon closable @close="error = ''" />
    <el-card shadow="never" class="work-card">
      <div v-if="views.length > 1" class="toolbar">
        <el-radio-group v-model="viewIndex" @change="onViewChange">
          <el-radio-button v-for="(view, index) in views" :key="view.action" :label="index">{{ view.label }}</el-radio-button>
        </el-radio-group>
      </div>
      <div class="toolbar">
        <el-input v-model="search" clearable placeholder="关键字 / ID" style="width: 230px" @keyup.enter="searchNow" @clear="searchNow" />
        <el-select v-if="view.statusOptions?.length" v-model="status" clearable placeholder="状态" style="width: 170px" @change="searchNow">
          <el-option v-for="option in view.statusOptions" :key="option.value" :label="option.label" :value="option.value" />
        </el-select>
        <template v-for="filter in view.extraFilters || []" :key="filter.key">
          <el-select v-if="filter.options?.length" v-model="extraFilters[filter.key]" clearable :placeholder="filter.label" style="width: 160px" @change="searchNow">
            <el-option v-for="option in filter.options" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
          <el-input v-else v-model="extraFilters[filter.key]" clearable :placeholder="filter.placeholder || filter.label" style="width: 150px" @keyup.enter="searchNow" @clear="searchNow" />
        </template>
        <el-input v-if="view.defaults?.domain !== undefined" v-model="domainFilter" placeholder="domain" style="width:150px" @keyup.enter="searchNow" />
        <el-input v-if="view.defaults?.group_id !== undefined" v-model="contextId" placeholder="group_id" style="width:150px" @keyup.enter="searchNow" />
        <el-input v-if="view.defaults?.id !== undefined" v-model="contextId" placeholder="id" style="width:150px" @keyup.enter="searchNow" />
        <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" @change="searchNow" />
        <el-button type="primary" :icon="Search" @click="searchNow">查询</el-button>
        <span class="total">{{ total === null ? '总数未知' : `共 ${total} 条` }}</span>
      </div>
      <div class="toolbar payload-toolbar">
        <el-select v-model="selectedAction" placeholder="选择操作" style="width: 240px">
          <el-option v-for="action in actions" :key="action.action" :label="action.label" :value="action.action" />
        </el-select>
        <el-input v-model="payloadText" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }" placeholder="操作 JSON（写操作需提供 reason；ID 等字段按接口契约填写）" />
        <el-button v-if="!props.actions?.find((item) => item.action === selectedAction)?.readOnly" type="warning" :loading="actionLoading" @click="runAction">执行操作</el-button>
        <el-button v-else type="primary" :loading="actionLoading" @click="runAction">读取数据</el-button>
      </div>
      <el-table v-loading="loading" :data="rows" stripe border class="responsive-table" empty-text="">
        <el-table-column v-for="key in columns" :key="key" :prop="key" :label="columnLabel(key)" min-width="150" show-overflow-tooltip>
          <template #default="scope">{{ cell(scope.row[key]) }}</template>
        </el-table-column>
        <el-table-column v-if="detailAction" label="详情" width="96" fixed="right">
          <template #default="scope"><el-button link type="primary" @click="openDetail(scope.row)">查看</el-button></template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败，请检查错误信息后重试' : '暂无数据'" /></template>
      </el-table>
      <div class="pager" v-if="total !== null">
        <el-pagination background layout="total, sizes, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" :page-sizes="[10, 20, 50, 100]" @size-change="changeLimit" @current-change="changePage" />
      </div>
    </el-card>
    <el-drawer v-model="detailVisible" title="记录详情" size="min(680px, 92vw)">
      <el-alert v-if="detailError" :title="detailError" type="error" show-icon />
      <pre class="detail-json">{{ detailText }}</pre>
    </el-drawer>
    <el-dialog v-model="resultVisible" title="操作结果" width="min(720px, 92vw)">
      <el-alert v-if="resultError" :title="resultError" type="error" show-icon />
      <el-table v-if="resultItems.length" :data="resultItems" border><el-table-column v-for="key in resultColumns" :key="key" :prop="key" :label="key" min-width="140" /></el-table>
      <pre v-else class="detail-json">{{ resultText }}</pre>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminExport, adminPost, type AdminRow } from "@/api/admin";

import type { AdminActionSpec, AdminViewSpec } from "@/api/admin";
const props = withDefaults(defineProps<{ title: string; subtitle: string; views: AdminViewSpec[]; actions?: AdminActionSpec[]; pageSize?: number }>(), { actions: () => [], pageSize: 20 });
const viewIndex = ref(0); const search = ref(""); const status = ref(""); const dateRange = ref<string[] | null>(null); const domainFilter = ref(String(props.views[0]?.defaults?.domain || "")); const contextId = ref(String(props.views[0]?.defaults?.id || props.views[0]?.defaults?.group_id || "")); const extraFilters = reactive<Record<string, string>>({});
const loading = ref(false); const actionLoading = ref(false); const error = ref(""); const detailError = ref(""); const resultError = ref("");
const rows = ref<AdminRow[]>([]); const total = ref<number | null>(null); const offset = ref(0); const limit = ref(props.pageSize);
const detailVisible = ref(false); const detailText = ref(""); const resultVisible = ref(false); const resultText = ref(""); const resultItems = ref<AdminRow[]>([]);
const actions = computed(() => props.actions || []);
const selectedAction = ref(props.actions[0]?.action || ""); const payloadText = ref(JSON.stringify(props.actions[0]?.defaults || {}, null, 2));
const view = computed(() => props.views[viewIndex.value] || props.views[0]);
const detailAction = computed(() => view.value?.detailAction);
const columns = computed(() => {
  const keys = rows.value[0] ? Object.keys(rows.value[0]) : [];
  return keys.filter((key) => !/(^code$|token|device_key|secret|password|stack|raw)/i.test(key)).slice(0, 9);
});
const resultColumns = computed(() => resultItems.value[0] ? Object.keys(resultItems.value[0]).filter((key) => !/(^code$|token|secret|password)/i.test(key)) : []);
function columnLabel(key: string) { return key.replace(/_/g, " "); }
function cell(value: unknown) { if (value == null) return "—"; if (typeof value === "object") return JSON.stringify(value); return String(value); }
function unwrap(result: unknown): { items: AdminRow[]; total: number | null } {
  if (Array.isArray(result)) return { items: result as AdminRow[], total: result.length };
  if (result && typeof result === "object") {
    const object = result as Record<string, unknown>;
    const candidate = Array.isArray(object.items) ? object.items : Array.isArray(object.apps) ? object.apps : [];
    return { items: candidate as AdminRow[], total: typeof object.total === "number" ? object.total : candidate.length || null };
  }
  return { items: [], total: null };
}
function requestPayload(): Record<string, unknown> {
  const payload: Record<string, unknown> = { ...(view.value?.defaults || {}), q: search.value.trim(), status: status.value || undefined, limit: limit.value, offset: offset.value };
  const action = view.value?.action || "";
  if (action === "audit-log") delete payload.status;
  if (action === "airport-comments-v2" && status.value) payload.visibility = status.value;
  if (action === "users-v2" && status.value) payload.banned = status.value === "banned" ? "true" : status.value === "active" ? "false" : status.value;
  if (action === "bans-v2" && status.value) payload.kind = status.value;
  if (view.value?.defaults?.domain !== undefined) payload.domain = domainFilter.value || view.value.defaults.domain;
  if (view.value?.defaults?.group_id !== undefined) payload.group_id = contextId.value;
  if (view.value?.defaults?.id !== undefined) payload.id = contextId.value;
  if (dateRange.value?.[0]) payload.from = dateRange.value[0]; if (dateRange.value?.[1]) payload.to = dateRange.value[1];
  for (const filter of view.value?.extraFilters || []) { const value = extraFilters[filter.key]; if (value !== undefined && value !== "") payload[filter.key] = value; }
  return payload;
}
async function load() {
  if (!view.value) return;
  loading.value = true; error.value = "";
  try { const result = await adminPost<unknown>(view.value.action, requestPayload()); const page = unwrap(result); rows.value = page.items; total.value = page.total; }
  catch (reason) { error.value = reason instanceof Error ? reason.message : "读取失败"; rows.value = []; total.value = null; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
function searchNow() { offset.value = 0; void load(); }
function onViewChange() { offset.value = 0; status.value = ""; const defaults = view.value?.defaults || {}; domainFilter.value = String(defaults.domain ?? ""); contextId.value = String(defaults.id ?? defaults.group_id ?? ""); for (const key of Object.keys(extraFilters)) delete extraFilters[key]; void load(); }
function changeLimit(size: number) { limit.value = size; offset.value = 0; void load(); }
function changePage(page: number) { offset.value = (page - 1) * limit.value; void load(); }
function parsePayload(text: string): Record<string, unknown> { const value: unknown = JSON.parse(text); if (!value || Array.isArray(value) || typeof value !== "object") throw new Error("JSON 顶层必须是对象"); return value as Record<string, unknown>; }
async function runAction() {
  const spec = actions.value.find((item) => item.action === selectedAction.value); if (!spec) return;
  let payload: Record<string, unknown>;
  try { payload = parsePayload(payloadText.value); }
  catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "JSON 格式无效"); return; }
  if (spec.dangerous && !String(payload.reason || "").trim()) { ElMessage.warning("该操作必须填写 reason 理由"); return; }
  if (spec.dangerous && payload.delta !== undefined && !String(payload.idempotency_key || "").trim()) { ElMessage.warning("积分调整必须填写幂等 key"); return; }
  try { await ElMessageBox.confirm(`将执行「${spec.label}」，请确认载荷和影响对象。`, "确认管理操作", { type: "warning", confirmButtonText: "确认执行" }); }
  catch { return; }
  actionLoading.value = true; resultError.value = "";
  try {
    if (spec.export) { await adminExport(payload as Parameters<typeof adminExport>[0]); resultText.value = "下载已开始"; resultItems.value = []; }
    else {
      const result = await adminPost<unknown>(spec.action, payload);
      if (!spec.readOnly && (!result || typeof result !== "object" || (result as Record<string, unknown>).ok !== true)) throw new Error("服务端未确认 ok:true，未报告成功");
      resultText.value = JSON.stringify(result, null, 2); resultItems.value = unwrap(result).items;
    }
    resultVisible.value = true; ElMessage.success("服务端已确认操作完成"); await load();
  } catch (reason) { resultError.value = reason instanceof Error ? reason.message : "操作失败"; resultText.value = ""; resultItems.value = []; resultVisible.value = true; ElMessage.error(resultError.value); }
  finally { actionLoading.value = false; }
}
async function openDetail(row: AdminRow) {
  const action = detailAction.value;
  if (!action) return;
  detailVisible.value = true; detailError.value = "详情读取中…"; detailText.value = "";
  const id = row.id ?? row.target_id;
  try { const payload: Record<string, unknown> = { id, domain: row.domain || domainFilter.value || view.value.defaults?.domain }; if (action === "content-detail" && row.source) payload.source = row.source; const result = await adminPost<unknown>(action, payload); detailText.value = JSON.stringify(result, null, 2); detailError.value = ""; }
  catch (reason) { detailError.value = reason instanceof Error ? reason.message : "详情读取失败"; }
}
watch(selectedAction, (action) => { const spec = props.actions.find((item) => item.action === action); payloadText.value = JSON.stringify(spec?.defaults || {}, null, 2); });
onMounted(() => { void load(); });
</script>

<style scoped>
.admin-workbench { padding: 14px 8px 20px; min-width: 0; }
.page-head { display:flex; align-items:flex-start; justify-content:space-between; gap:14px; padding:0 6px 10px; }
.page-head h2 { margin:0; font-size:18px; color:var(--el-text-color-primary); }
.page-head p { margin:5px 0 0; color:var(--el-text-color-secondary); font-size:13px; }
.work-card { margin-top:6px; }
.toolbar { display:flex; flex-wrap:wrap; align-items:center; gap:10px; margin-bottom:12px; }
.payload-toolbar { align-items:flex-start; }
.payload-toolbar :deep(.el-textarea) { flex:1; min-width:240px; }
.total { margin-left:auto; color:var(--el-text-color-secondary); }
.responsive-table { width:100%; overflow:auto; }
.pager { display:flex; justify-content:flex-end; overflow-x:auto; margin-top:16px; }
.detail-json { white-space:pre-wrap; overflow-wrap:anywhere; max-height:70vh; overflow:auto; padding:12px; background:var(--el-fill-color-light); border-radius:6px; }
@media(max-width:680px) { .toolbar > * { max-width:100%; } .page-head { padding-left:0; } }
</style>
