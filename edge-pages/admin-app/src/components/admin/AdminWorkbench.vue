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
      <div v-if="actions.length" class="action-panel">
        <div class="toolbar action-head">
          <el-select v-model="selectedActionIndex" placeholder="选择操作" style="width: 240px">
            <el-option v-for="(action, index) in actions" :key="index" :label="action.label" :value="index" />
          </el-select>
          <el-tag v-if="selectedRow" closable @close="selectedRow = null">已选行 #{{ rowLabel(selectedRow) }}</el-tag>
          <el-button v-if="selectedRow" link type="primary" @click="applyRowToForm(selectedRow)">填入选中行</el-button>
          <el-button v-if="!selectedSpec?.readOnly" type="warning" :loading="actionLoading" @click="runAction">执行操作</el-button>
          <el-button v-else type="primary" :loading="actionLoading" @click="runAction">读取数据</el-button>
        </div>
        <div v-if="actionFields.length" class="action-form">
          <div v-for="field in actionFields" :key="field.key" class="action-field">
            <label>{{ field.label }}<span v-if="field.required" class="required">*</span></label>
            <el-switch v-if="field.type === 'switch'" v-model="actionForm[field.key]" />
            <el-input-number v-else-if="field.type === 'number'" v-model="actionForm[field.key]" :min="field.min ?? -1000000000" :max="field.max ?? 1000000000" controls-position="right" style="width: 160px" />
            <el-select v-else-if="field.type === 'select'" v-model="actionForm[field.key]" clearable filterable :multiple="Boolean(field.multiple)" :allow-create="Boolean(field.allowCreate)" :default-first-option="Boolean(field.allowCreate)" :reserve-keyword="false" :placeholder="field.placeholder || field.label" style="width: 190px">
              <el-option v-for="option in field.options || []" :key="String(option.value)" :label="option.label" :value="option.value" />
            </el-select>
            <el-input v-else-if="field.type === 'textarea'" v-model="actionForm[field.key]" type="textarea" :autosize="{ minRows: 1, maxRows: 4 }" :placeholder="field.placeholder || field.label" style="width: 260px" />
            <el-input v-else v-model="actionForm[field.key]" :placeholder="field.placeholder || field.label" style="width: 200px" />
          </div>
        </div>
      </div>
      <el-table v-loading="loading" :data="rows" stripe border class="responsive-table" empty-text="" :row-class-name="rowClass">
        <el-table-column v-if="actions.length" label="选择" width="74" fixed="left">
          <template #default="scope"><el-button link type="primary" @click="selectRow(scope.row)">选中</el-button></template>
        </el-table-column>
        <el-table-column v-for="key in columns" :key="key" :prop="key" :label="columnLabel(key)" min-width="150" show-overflow-tooltip>
          <template #default="scope">{{ cell(scope.row[key]) }}</template>
        </el-table-column>
        <el-table-column v-if="hasRowActions" label="快捷操作" width="240" fixed="right">
          <template #default="scope">
            <el-button v-for="(item, index) in rowActionsFor(scope.row)" :key="index" link :type="item.dangerous ? 'warning' : 'primary'" :loading="rowActionLoading === rowActionKey(scope.row, item)" @click="runRowAction(scope.row, item)">{{ rowActionLabel(item, scope.row) }}</el-button>
          </template>
        </el-table-column>
        <el-table-column v-if="detailAction" label="详情" width="96" fixed="right">
          <template #default="scope"><el-button link type="primary" @click="openDetail(scope.row)">查看</el-button></template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败，请检查错误信息后重试' : '暂无数据'" /></template>
      </el-table>
      <div class="pager" v-if="total !== null">
        <el-pagination background layout="total, sizes, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" :page-sizes="[10, 20, 50, 100]" @size-change="changeLimit" @current-change="changePage" />
      </div>
      <el-card v-if="activeRemovals.length" shadow="never" class="removals">
        <template #header>已移除成员（可恢复）</template>
        <el-table :data="activeRemovals" size="small" stripe>
          <el-table-column prop="id" label="移除记录 ID" width="110" />
          <el-table-column prop="member" label="成员" min-width="120" />
          <el-table-column prop="member_name" label="成员名" min-width="120" />
          <el-table-column prop="reason" label="理由" min-width="150" />
          <el-table-column prop="removed_at" label="移除时间" min-width="170" />
          <el-table-column label="操作" width="150"><template #default="scope"><el-button link type="primary" @click="fillRemoval(scope.row)">填入</el-button><el-button link type="success" @click="restoreRemoval(scope.row)">恢复</el-button></template></el-table-column>
        </el-table>
      </el-card>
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
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminExport, adminPost, type AdminRow } from "@/api/admin";

import type { AdminActionSpec, AdminRowAction, AdminViewSpec } from "@/api/admin";

type FieldOption = { label: string; value: string | number | boolean };
type ActionField = { key: string; label: string; type?: "text" | "textarea" | "number" | "select" | "switch"; options?: FieldOption[]; required?: boolean; multiple?: boolean; allowCreate?: boolean; placeholder?: string; min?: number; max?: number };

const FIELD_LABELS: Record<string, string> = {
  id: "对象 ID", user_id: "用户 ID", conversation_id: "群组 ID", group_id: "群组 ID", plan_id: "方案 ID",
  airport_id: "机场 ID", removal_id: "移除记录 ID", member: "成员", reason: "理由", note: "备注", hidden: "隐藏/恢复",
  visibility: "可见性", removed: "撤回", domain: "业务域", action: "审核动作", kinds: "封禁类型", kind: "类型",
  title: "标题", announcement: "公告", intro: "简介", tags: "标签", delta: "积分变动", idempotency_key: "幂等 key",
  active: "启用", detail: "详情", price: "价格", stock: "库存", seller: "卖家", seller_id: "卖家 ID",
  merged_into: "合并到申请 ID", confirmed_amount: "确认金额", payment_time: "付款时间", name: "名称",
  amount_yuan: "金额（元）", anonymous: "匿名", status: "状态",
};
const DOMAIN_LABELS: Record<string, string> = {
  comments: "评论", posts: "帖子", post_comments: "帖子回复", plans: "用户方案",
  shared_plan_comments: "分享方案评论", shared_plans: "分享方案", description: "描述修正",
  level: "级别修正", package: "包新增", update: "更新报告", crash: "崩溃报告", tweak: "调试报告",
  operation: "操作失败", telemetry: "遥测事件",
};
const REQUIRED_FIELDS: Record<string, string[]> = {
  "airport-comment-visibility-v2": ["id", "visibility", "reason"],
  "airport-comment-history": ["id"],
  "content-moderate": ["domain", "id", "reason"],
  "comment-report-action": ["id", "action"],
  "content-context": ["domain", "id"],
  "shared-plan-moderate": ["id", "reason"],
  "shared-plan-comment-moderate": ["id", "reason"],
  "chat-group-update": ["id"],
  "chat-message-moderate": ["id", "reason"],
  "chat-member-remove": ["conversation_id", "member", "reason"],
  "chat-member-restore": ["removal_id", "reason"],
  "fix-review": ["domain", "id", "action"],
  "hyperos-review-moderate": ["id", "reason"],
  "points-adjust": ["user_id", "delta", "reason", "idempotency_key"],
  "points-offer-toggle": ["id", "reason"],
  "points-offer-save": ["title", "price", "stock", "kind", "seller_id"],
  "points-order-update": ["id", "status", "reason"],
  "points-codes-void": ["id", "reason"],
  "recommend-suggestion-review": ["id", "action"],
  "sponsor-claim-review-v2": ["id", "action"],
  "sponsor-claim-reopen": ["id", "reason"],
  "sponsor-entry-update": ["id"],
  "user-note-save": ["user_id"],
  "ban-v2": ["user_id", "kinds", "reason"],
  "unban-v2": ["id"],
  "diagnostics-note-save": ["domain", "id", "status"],
};

function option(value: string, label?: string): FieldOption { return { label: label || value, value }; }
function selectOptions(action: string, key: string): FieldOption[] | null {
  if (key === "domain") {
    if (action === "content-moderate" || action === "content-context") return ["comments", "posts", "post_comments", "plans", "shared_plan_comments", "shared_plans"].map((v) => option(v, DOMAIN_LABELS[v] || v));
    if (action === "fix-review") return ["description", "level", "package"].map((v) => option(v, DOMAIN_LABELS[v] || v));
    if (action === "diagnostics-note-save") return ["update", "crash", "tweak", "operation", "telemetry"].map((v) => option(v, DOMAIN_LABELS[v] || v));
  }
  if (key === "action") {
    if (action === "comment-report-action") return [option("approve", "一键封禁并处理"), option("delete_comment", "删除评论并清理举报"), option("revoke", "撤销封禁并删除举报单"), option("delete_report", "仅删除举报单（保留封禁）")];
    if (action === "fix-review") return [option("approve", "通过"), option("reject", "驳回"), option("reopen", "重开")];
    if (action === "recommend-suggestion-review") return [option("approve", "通过"), option("reject", "驳回"), option("merge", "合并"), option("reopen", "重开")];
    if (action === "sponsor-claim-review-v2") return [option("approve", "核对通过"), option("reject", "驳回")];
  }
  if (key === "kind") {
    if (action === "unban-v2") return [option("user", "用户"), option("device", "设备指纹"), option("token", "Token 指纹")];
    if (action === "points-offer-save") return [option("airport", "机场"), option("invite", "邀请"), option("account", "账号"), option("other", "其他")];
  }
  if (key === "status") {
    if (action === "points-order-update") return [option("completed", "已完成"), option("refunded", "已退款")];
    if (action === "diagnostics-note-save") return [option("open", "待处理"), option("processing", "处理中"), option("resolved", "已解决"), option("ignored", "已忽略")];
  }
  if (key === "visibility") return [option("author_only", "仅作者可见"), option("public", "恢复公开"), option("hidden", "软隐藏")];
  if (key === "kinds") return [option("user", "用户"), option("device", "设备指纹"), option("token", "Token 指纹")];
  return null;
}
function buildActionFields(spec: AdminActionSpec | undefined): ActionField[] {
  if (!spec) return [];
  const defaults = spec.defaults || {};
  const required = new Set(REQUIRED_FIELDS[spec.action] || []);
  if (spec.dangerous && Object.prototype.hasOwnProperty.call(defaults, "reason")) required.add("reason");
  const fields: ActionField[] = [];
  for (const [key, value] of Object.entries(defaults)) {
    const field: ActionField = { key, label: FIELD_LABELS[key] || key, required: required.has(key) };
    if (typeof value === "boolean") field.type = "switch";
    else if (typeof value === "number") field.type = "number";
    else if (Array.isArray(value)) {
      field.type = "select"; field.multiple = true; field.allowCreate = key === "tags";
      const options = selectOptions(spec.action, key); if (options) field.options = options;
    } else {
      const options = selectOptions(spec.action, key);
      if (options) { field.type = "select"; field.options = options; }
      else if (["reason", "note", "announcement", "intro", "detail"].includes(key)) field.type = "textarea";
      else field.type = "text";
    }
    if (key === "payment_time") field.placeholder = "如 2026-12-26T10:00:00Z";
    if (key === "idempotency_key") field.placeholder = "唯一 key，重复提交不会重复调整";
    if (key === "delta") { field.min = -100000; field.max = 100000; }
    if (key === "price") { field.min = 1; field.max = 5000; }
    if (key === "stock") { field.min = 0; field.max = 999; }
    fields.push(field);
  }
  return fields;
}

const props = withDefaults(defineProps<{ title: string; subtitle: string; views: AdminViewSpec[]; actions?: AdminActionSpec[]; pageSize?: number }>(), { actions: () => [], pageSize: 20 });
const route = useRoute(); const router = useRouter();
const viewIndex = ref(0); const search = ref(""); const status = ref(""); const dateRange = ref<string[] | null>(null); const domainFilter = ref(String(props.views[0]?.defaults?.domain || "")); const contextId = ref(String(props.views[0]?.defaults?.id || props.views[0]?.defaults?.group_id || "")); const extraFilters = reactive<Record<string, string>>({});
const loading = ref(false); const actionLoading = ref(false); const rowActionLoading = ref(""); const error = ref(""); const detailError = ref(""); const resultError = ref("");
const rows = ref<AdminRow[]>([]); const total = ref<number | null>(null); const offset = ref(0); const limit = ref(props.pageSize);
const detailVisible = ref(false); const detailText = ref(""); const resultVisible = ref(false); const resultText = ref(""); const resultItems = ref<AdminRow[]>([]);
const actions = computed(() => props.actions || []);
const selectedActionIndex = ref(0); const selectedRow = ref<AdminRow | null>(null); const activeRemovals = ref<AdminRow[]>([]);
const actionForm = reactive<Record<string, any>>({});
const selectedSpec = computed(() => actions.value[selectedActionIndex.value] || actions.value[0]);
const actionFields = computed(() => buildActionFields(selectedSpec.value));
const view = computed(() => props.views[viewIndex.value] || props.views[0]);
const detailAction = computed(() => view.value?.detailAction);
const hasRowActions = computed(() => (view.value?.rowActions?.length ?? 0) > 0);
function rowActionsFor(row: AdminRow): AdminRowAction[] { return (view.value?.rowActions || []).filter((item) => !item.when || item.when(row)); }
function rowActionLabel(item: AdminRowAction, row: AdminRow) { return typeof item.label === "function" ? item.label(row) : item.label; }
function rowActionKey(row: AdminRow, item: AdminRowAction) { return `${rowLabel(row)}|${rowActionLabel(item, row)}`; }
async function runRowAction(row: AdminRow, item: AdminRowAction) {
  const label = rowActionLabel(item, row);
  const context = { contextId: contextId.value };
  if (item.to) { void router.push(item.to(row, context)); return; }
  const text = typeof item.confirm === "function" ? item.confirm(row) : (item.confirm || `确认执行「${label}」？`);
  try { await ElMessageBox.confirm(text, "确认操作", { type: "warning", confirmButtonText: "确认" }); } catch { return; }
  if (!item.action || !item.payload) return;
  rowActionLoading.value = rowActionKey(row, item);
  try {
    const result = await adminPost<unknown>(item.action, item.payload(row, context));
    if (!result || typeof result !== "object" || (result as Record<string, unknown>).ok !== true) throw new Error("服务端未确认 ok:true，未报告成功");
    ElMessage.success("操作完成"); await load();
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "操作失败"); }
  finally { rowActionLoading.value = ""; }
}
const columns = computed(() => {
  const keys = rows.value[0] ? Object.keys(rows.value[0]) : [];
  return keys.filter((key) => !/(^code$|token|device_key|secret|password|stack|raw)/i.test(key)).slice(0, 9);
});
const resultColumns = computed(() => resultItems.value[0] ? Object.keys(resultItems.value[0]).filter((key) => !/(^code$|token|secret|password)/i.test(key)) : []);
function columnLabel(key: string) { return key.replace(/_/g, " "); }
function cell(value: unknown) { if (value == null) return "—"; if (typeof value === "object") return JSON.stringify(value); return String(value); }
function rowLabel(row: AdminRow) { return String(row.id ?? row.target_id ?? row.user_id ?? row.member ?? ""); }
function rowClass({ row }: { row: AdminRow; rowIndex?: number }) {
  if (!selectedRow.value) return "";
  const current = rowLabel(row), selected = rowLabel(selectedRow.value);
  return current && current === selected ? "selected-row" : "";
}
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
  try {
    const result = await adminPost<unknown>(view.value.action, requestPayload());
    const page = unwrap(result);
    rows.value = page.items; total.value = page.total;
    const removals = result && typeof result === "object" ? (result as Record<string, unknown>).active_removals : null;
    activeRemovals.value = Array.isArray(removals) ? removals as AdminRow[] : [];
  }
  catch (reason) { error.value = reason instanceof Error ? reason.message : "读取失败"; rows.value = []; total.value = null; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
function searchNow() { offset.value = 0; void load(); }
function onViewChange() { offset.value = 0; status.value = ""; const defaults = view.value?.defaults || {}; domainFilter.value = String(defaults.domain ?? ""); contextId.value = String(defaults.id ?? defaults.group_id ?? ""); for (const key of Object.keys(extraFilters)) delete extraFilters[key]; selectedRow.value = null; initActionForm(); void load(); }
function changeLimit(size: number) { limit.value = size; offset.value = 0; void load(); }
function changePage(page: number) { offset.value = (page - 1) * limit.value; void load(); }
function initActionForm() {
  for (const key of Object.keys(actionForm)) delete actionForm[key];
  const defaults = selectedSpec.value?.defaults || {};
  for (const [key, value] of Object.entries(defaults)) actionForm[key] = Array.isArray(value) ? [...value] : value;
  if (actionForm.domain !== undefined && !actionForm.domain && view.value?.defaults?.domain) actionForm.domain = view.value.defaults.domain;
  if (selectedRow.value) applyRowToForm(selectedRow.value);
}
function applyRowToForm(row: AdminRow) {
  const currentView = view.value?.action;
  const map: Record<string, unknown> = {
    id: row.id ?? row.target_id,
    user_id: row.user_id ?? row.id,
    conversation_id: row.conversation_id ?? (currentView === "chat-group-members" ? contextId.value : row.id),
    group_id: row.conversation_id ?? contextId.value,
    plan_id: row.plan_id ?? row.id,
    airport_id: row.airport_id ?? row.id,
    removal_id: row.removal_id ?? row.id,
    member: row.member ?? row.author_id,
  };
  for (const key of Object.keys(actionForm)) {
    const value = map[key];
    if (value !== undefined && value !== null && value !== "") actionForm[key] = String(value);
  }
}
function selectRow(row: AdminRow) { selectedRow.value = row; applyRowToForm(row); }
function fillRemoval(row: AdminRow) {
  if (actionForm.removal_id !== undefined) actionForm.removal_id = String(row.id ?? "");
  if (actionForm.conversation_id !== undefined && row.conversation_id) actionForm.conversation_id = String(row.conversation_id);
  if (actionForm.member !== undefined && row.member) actionForm.member = String(row.member);
  ElMessage.success("已填入移除记录 ID，选择「恢复移除成员」后执行");
}
async function restoreRemoval(row: AdminRow) {
  try { await ElMessageBox.confirm(`确认恢复成员 ${String(row.member_name || row.member || "")}？`, "恢复移除成员", { type: "warning", confirmButtonText: "确认" }); } catch { return; }
  rowActionLoading.value = `removal:${String(row.id)}`;
  try {
    const result = await adminPost<unknown>("chat-member-restore", { removal_id: row.id, reason: "后台恢复成员" });
    if (!result || typeof result !== "object" || (result as Record<string, unknown>).ok !== true) throw new Error("服务端未确认 ok:true，未报告成功");
    ElMessage.success("成员已恢复"); await load();
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "恢复失败"); }
  finally { rowActionLoading.value = ""; }
}
function buildPayload(): Record<string, unknown> {
  const payload: Record<string, unknown> = {};
  for (const field of actionFields.value) {
    let value = actionForm[field.key];
    if (value === undefined || value === null) continue;
    if (typeof value === "string") value = value.trim();
    payload[field.key] = value;
  }
  return payload;
}
async function runAction() {
  const spec = selectedSpec.value; if (!spec) return;
  const payload = buildPayload();
  for (const field of actionFields.value) {
    if (!field.required) continue;
    const value = payload[field.key];
    if (value === undefined || value === null || value === "" || (Array.isArray(value) && value.length === 0)) { ElMessage.warning(`请填写：${field.label}`); return; }
  }
  if (spec.action === "points-adjust" && Number(payload.delta ?? 0) === 0) { ElMessage.warning("积分变动不能为 0"); return; }
  if (spec.action === "points-offer-save" && !(Number(payload.price) >= 1)) { ElMessage.warning("商品价格至少为 1"); return; }
  if (spec.dangerous && Object.prototype.hasOwnProperty.call(spec.defaults || {}, "reason") && !String(payload.reason || "").trim()) { ElMessage.warning("该操作必须填写理由"); return; }
  if (spec.action === "recommend-suggestion-review" && payload.action === "merge" && !String(payload.merged_into || "").trim()) { ElMessage.warning("合并必须填写目标申请 ID"); return; }
  if (spec.action === "sponsor-claim-review-v2" && payload.action === "approve" && (!(Number(payload.confirmed_amount) > 0) || !String(payload.payment_time || "").trim())) { ElMessage.warning("核对通过需要确认金额与付款时间"); return; }
  try { await ElMessageBox.confirm(`将执行「${spec.label}」，请确认对象与参数。`, "确认管理操作", { type: "warning", confirmButtonText: "确认执行" }); }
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
watch(selectedActionIndex, () => initActionForm());
function applyRouteQuery() {
  const query = route.query;
  const q = query.q;
  if (typeof q === "string" && q !== "") search.value = q;
  const domain = query.domain;
  if (typeof domain === "string" && domain !== "") {
    const index = props.views.findIndex((item) => item.defaults?.domain === domain);
    if (index >= 0) {
      viewIndex.value = index;
      const defaults = props.views[index].defaults || {};
      domainFilter.value = String(defaults.domain ?? "");
      contextId.value = String(defaults.id ?? defaults.group_id ?? "");
    }
  }
  for (const key of Object.keys(extraFilters)) delete extraFilters[key];
  for (const filter of view.value?.extraFilters || []) {
    const value = query[filter.key];
    if (typeof value === "string" && value !== "") extraFilters[filter.key] = value;
  }
}
watch(() => route.query, (query) => {
  const relevant = ["author_id", "domain", "plan_id", "airport_id", "q"].some((key) => typeof query[key] === "string" && query[key] !== "");
  if (!relevant) return;
  applyRouteQuery();
  searchNow();
});
onMounted(() => { applyRouteQuery(); initActionForm(); void load(); });
</script>

<style scoped>
.admin-workbench { padding: 14px 8px 20px; min-width: 0; }
.page-head { display:flex; align-items:flex-start; justify-content:space-between; gap:14px; padding:0 6px 10px; }
.page-head h2 { margin:0; font-size:18px; color:var(--el-text-color-primary); }
.page-head p { margin:5px 0 0; color:var(--el-text-color-secondary); font-size:13px; }
.work-card { margin-top:6px; }
.toolbar { display:flex; flex-wrap:wrap; align-items:center; gap:10px; margin-bottom:12px; }
.total { margin-left:auto; color:var(--el-text-color-secondary); }
.action-panel { border:1px solid var(--el-border-color-lighter); border-radius:8px; padding:12px 14px 4px; margin-bottom:14px; background:var(--el-fill-color-lighter); }
.action-head { margin-bottom:8px; }
.action-form { display:flex; flex-wrap:wrap; gap:10px 18px; align-items:flex-start; margin-bottom:8px; }
.action-field { display:flex; flex-direction:column; gap:4px; }
.action-field > label { font-size:12px; color:var(--el-text-color-secondary); }
.action-field .required { color:var(--el-color-danger); margin-left:2px; }
.responsive-table { width:100%; overflow:auto; }
.responsive-table :deep(.selected-row td) { background:var(--el-color-primary-light-9) !important; }
.pager { display:flex; justify-content:flex-end; overflow-x:auto; margin-top:16px; }
.removals { margin-top:14px; }
.detail-json { white-space:pre-wrap; overflow-wrap:anywhere; max-height:70vh; overflow:auto; padding:12px; background:var(--el-fill-color-light); border-radius:6px; }
@media(max-width:680px) { .toolbar > * { max-width:100%; } .page-head { padding-left:0; } .action-field { width:100%; } .action-field .el-select, .action-field .el-input, .action-field .el-textarea { width:100% !important; } }
</style>
