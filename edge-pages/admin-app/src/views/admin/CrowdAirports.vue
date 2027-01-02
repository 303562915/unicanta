<template>
  <div class="admin-page">
    <header class="admin-page__head">
      <div>
        <h2>机场众筹管理</h2>
        <p>查看认筹进度、调整团购信息并归档测试或已结束项目</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" :disabled="busy" @click="refresh">刷新</el-button>
    </header>

    <el-alert v-if="permissionError" class="crowd-alert" type="warning" :title="permissionError" :closable="false" show-icon />
    <el-alert v-else-if="!permissionLoading && !canManage" class="crowd-alert" type="info" title="当前账号可查看众筹详情；编辑、归档和恢复需要机场管理权限。" :closable="false" show-icon />

    <el-card shadow="never" class="admin-card">
      <div class="admin-toolbar">
        <el-input v-model="search" clearable placeholder="搜索名称 / ID / 发起人" class="crowd-search" @keyup.enter="searchNow" @clear="searchNow" />
        <el-button type="primary" :icon="Search" @click="searchNow">搜索</el-button>
        <el-select v-model="status" aria-label="项目状态" style="width: 130px" @change="filterNow">
          <el-option label="全部状态" value="all" />
          <el-option label="进行中" value="open" />
          <el-option label="已成团" value="funded" />
          <el-option label="已关闭" value="closed" />
        </el-select>
        <el-select v-model="archived" aria-label="归档状态" style="width: 130px" @change="filterNow">
          <el-option label="正常项目" value="active" />
          <el-option label="已归档" value="archived" />
          <el-option label="全部项目" value="all" />
        </el-select>
        <el-select v-model="sort" aria-label="项目排序" style="width: 140px" @change="filterNow">
          <el-option label="最新创建" value="created_desc" />
          <el-option label="最早创建" value="created_asc" />
          <el-option label="按名称" value="name" />
          <el-option label="认筹人数" value="joined" />
        </el-select>
      </div>
      <el-alert v-if="listError" class="crowd-alert" type="error" :closable="false" show-icon>
        <template #title>{{ listError }} <el-button link type="primary" @click="load">重试</el-button></template>
      </el-alert>
      <el-table v-loading="loading" :data="rows" row-key="id" stripe>
        <el-table-column prop="id" label="众筹 ID" width="165" />
        <el-table-column label="项目" min-width="190">
          <template #default="scope">
            <strong>{{ scope.row.name }}</strong>
            <div class="admin-sub">{{ scope.row.author || '未知发起人' }} · #{{ scope.row.author_id || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="145">
          <template #default="scope">
            <strong>{{ scope.row.joined }} / {{ scope.row.target }}</strong>
            <el-progress :percentage="progress(scope.row)" :status="scope.row.status === 'funded' ? 'success' : undefined" :show-text="false" />
          </template>
        </el-table-column>
        <el-table-column label="人均 / 总价" min-width="150">
          <template #default="scope">{{ scope.row.share || '—' }}<div class="admin-sub">{{ scope.row.total_price == null ? '总价未填' : `总价 ¥${scope.row.total_price}` }}</div></template>
        </el-table-column>
        <el-table-column label="周期" width="100"><template #default="scope">{{ periodLabel(scope.row.period) }}</template></el-table-column>
        <el-table-column label="状态" width="145">
          <template #default="scope">
            <div class="crowd-tags"><el-tag :type="statusType(scope.row.status)">{{ statusLabel(scope.row.status) }}</el-tag><el-tag v-if="scope.row.archived" type="info">已归档</el-tag></div>
          </template>
        </el-table-column>
        <el-table-column label="合买群" width="100"><template #default="scope">{{ scope.row.group_id || '—' }}</template></el-table-column>
        <el-table-column label="创建时间" min-width="165"><template #default="scope">{{ formatTime(scope.row.created_at) }}</template></el-table-column>
        <el-table-column label="操作" :width="canManage ? 200 : 80" fixed="right">
          <template #default="scope">
            <el-button link type="primary" @click="openDetail(scope.row)">详情</el-button>
            <template v-if="canManage">
              <el-button link type="primary" :disabled="busy" @click="openEdit(scope.row)">编辑</el-button>
              <el-button v-if="!scope.row.archived" link type="warning" :loading="actingId === scope.row.id" :disabled="busy" @click="archiveRow(scope.row)">归档</el-button>
              <el-button v-else link type="success" :loading="actingId === scope.row.id" :disabled="busy" @click="restoreRow(scope.row)">恢复</el-button>
            </template>
          </template>
        </el-table-column>
        <template #empty><el-empty :description="listError ? '暂时无法读取众筹项目' : '没有符合条件的众筹项目'" /></template>
      </el-table>
      <el-pagination class="crowd-pager" background layout="total, prev, pager, next, sizes" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" :page-sizes="[10, 20, 50, 100]" @size-change="changeLimit" @current-change="changePage" />
    </el-card>

    <el-drawer v-model="detailVisible" title="众筹项目详情" size="min(640px, 100%)">
      <template v-if="detailRow">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="众筹 ID">{{ detailRow.id }}</el-descriptions-item>
          <el-descriptions-item label="项目名称">{{ detailRow.name }}</el-descriptions-item>
          <el-descriptions-item label="发起人">{{ detailRow.author || '未知发起人' }} · #{{ detailRow.author_id || '—' }}</el-descriptions-item>
          <el-descriptions-item label="注册链接"><el-link v-if="detailUrl" :href="detailUrl" target="_blank" rel="noopener noreferrer" type="primary" class="crowd-link">{{ detailRow.url }}</el-link><span v-else>{{ detailRow.url || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="项目简介"><span class="crowd-text">{{ detailRow.summary || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="认筹进度">{{ detailRow.joined }} / {{ detailRow.target }} 人</el-descriptions-item>
          <el-descriptions-item label="人均说明">{{ detailRow.share || '—' }}</el-descriptions-item>
          <el-descriptions-item label="整单总价">{{ detailRow.total_price == null ? '未填写' : `¥${detailRow.total_price}` }}</el-descriptions-item>
          <el-descriptions-item label="付款周期">{{ periodLabel(detailRow.period) }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusLabel(detailRow.status) }}{{ detailRow.archived ? ' · 已归档' : '' }}</el-descriptions-item>
          <el-descriptions-item label="合买群 ID">{{ detailRow.group_id || '—' }}</el-descriptions-item>
          <el-descriptions-item label="补充说明"><span class="crowd-text">{{ detailRow.details || '—' }}</span></el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatTime(detailRow.created_at) }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ formatTime(detailRow.updated_at) }}</el-descriptions-item>
          <template v-if="detailRow.archived">
            <el-descriptions-item label="归档时间">{{ formatTime(detailRow.archived_at) }}</el-descriptions-item>
            <el-descriptions-item label="归档理由"><span class="crowd-text">{{ detailRow.archive_reason || '未记录' }}</span></el-descriptions-item>
          </template>
        </el-descriptions>
        <el-button v-if="canManage" class="detail-edit" type="primary" :disabled="busy" @click="openEdit(detailRow)">编辑项目</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="dialogVisible" title="编辑众筹项目" width="min(640px, calc(100vw - 32px))" :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving">
      <el-alert v-if="editing?.archived" class="crowd-alert" type="info" title="该项目已归档；保存资料后仍保持归档状态。" :closable="false" show-icon />
      <el-alert v-if="saveError" class="crowd-alert" type="error" :title="saveError" :closable="false" show-icon />
      <el-form ref="formRef" :model="form" :rules="rules" :disabled="saving || !canManage" label-width="100px">
        <el-form-item label="项目名称" prop="name"><el-input v-model="form.name" maxlength="80" show-word-limit /></el-form-item>
        <el-form-item label="注册链接" prop="url"><el-input v-model="form.url" maxlength="400" placeholder="https://...（选填）" /></el-form-item>
        <el-form-item label="人均说明" prop="share"><el-input v-model="form.share" maxlength="80" placeholder="例如：¥2 / 人 / 月" /></el-form-item>
        <el-form-item label="项目简介" prop="summary"><el-input v-model="form.summary" type="textarea" :rows="3" maxlength="600" show-word-limit /></el-form-item>
        <el-form-item label="目标人数" prop="target">
          <el-input-number v-model="form.target" :min="1" :max="999" :precision="0" />
          <span class="field-note">当前已认筹 {{ editing?.joined ?? 0 }} 人，认筹记录不在此编辑</span>
        </el-form-item>
        <el-form-item label="状态" prop="status"><el-select v-model="form.status"><el-option label="进行中" value="open" /><el-option label="已成团" value="funded" /><el-option label="已关闭" value="closed" /></el-select></el-form-item>
        <el-form-item label="付款周期" prop="period"><el-select v-model="form.period"><el-option label="未填写" value="" /><el-option v-for="item in periods" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
        <el-form-item label="整单总价" prop="total_price"><el-input-number v-model="form.total_price" :min="0" :max="100000000" :precision="2" :step="1" /><span class="field-note">元，留空表示未填写</span></el-form-item>
        <el-form-item label="补充说明" prop="details"><el-input v-model="form.details" type="textarea" :rows="4" maxlength="2000" show-word-limit /></el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!canManage" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminPost, type AdminMe, type CrowdAirport, type PageResult } from "../../api/admin";

const loading = ref(false);
const saving = ref(false);
const actingId = ref("");
const busy = computed(() => saving.value || Boolean(actingId.value));
const search = ref("");
const activeSearch = ref("");
const status = ref("all");
const archived = ref("active");
const sort = ref("created_desc");
const rows = ref<CrowdAirport[]>([]);
const total = ref(0);
const limit = ref(20);
const offset = ref(0);
const listError = ref("");
const adminRole = ref("");
const permissionLoading = ref(true);
const permissionError = ref("");
const canManage = computed(() => ["superadmin", "airport"].includes(adminRole.value));
const detailVisible = ref(false);
const detailRow = ref<CrowdAirport>();
const detailUrl = computed(() => validUrl(detailRow.value?.url || ""));
const dialogVisible = ref(false);
const editing = ref<CrowdAirport>();
const formRef = ref<FormInstance>();
const saveError = ref("");
let listRequest = 0;
let permissionRequest = 0;
let disposed = false;
const periods = [
  { value: "month", label: "月付" }, { value: "quarter", label: "季付" },
  { value: "half", label: "半年付" }, { value: "year", label: "年付" }, { value: "once", label: "一次性" },
];
const form = reactive({ name: "", url: "", share: "", summary: "", target: 5 as number | undefined, status: "open" as CrowdAirport["status"], period: "", total_price: undefined as number | undefined, details: "" });
const rules: FormRules = {
  name: [
    { required: true, whitespace: true, message: "请填写项目名称", trigger: "blur" },
    { max: 80, message: "项目名称最多 80 字符", trigger: "blur" },
  ],
  url: [{ validator: (_rule, value: string, callback) => {
    const url = value.trim();
    callback(!url || (url.length <= 400 && validUrl(url)) ? undefined : new Error("请填写不超过 400 字符的 HTTP 或 HTTPS 链接，且不能含空白"));
  }, trigger: "blur" }],
  share: [{ max: 80, message: "人均说明最多 80 字符", trigger: "blur" }],
  summary: [{ max: 600, message: "项目简介最多 600 字符", trigger: "blur" }],
  target: [{ validator: (_rule, value: unknown, callback) => {
    callback(typeof value === "number" && Number.isInteger(value) && value >= 1 && value <= 999 ? undefined : new Error("目标人数须为 1 至 999 的整数"));
  }, trigger: "change" }],
  status: [{ validator: (_rule, value: string, callback) => callback(["open", "funded", "closed"].includes(value) ? undefined : new Error("请选择有效的项目状态")), trigger: "change" }],
  period: [{ validator: (_rule, value: string, callback) => callback(!value || periods.some((item) => item.value === value) ? undefined : new Error("请选择有效的付款周期")), trigger: "change" }],
  total_price: [{ validator: (_rule, value: unknown, callback) => {
    callback(value == null || (typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= 100000000) ? undefined : new Error("总价须为 0 至 100000000 元，或留空"));
  }, trigger: "change" }],
  details: [{ max: 2000, message: "补充说明最多 2000 字符", trigger: "blur" }],
};

const periodLabel = (value: string) => periods.find((item) => item.value === value)?.label || "未填写";
const statusLabels: Record<CrowdAirport["status"], string> = { open: "进行中", funded: "已成团", closed: "已关闭" };
const statusLabel = (value: CrowdAirport["status"]) => statusLabels[value] || value;
const statusType = (value: CrowdAirport["status"]) => value === "funded" ? "success" : value === "closed" ? "info" : "warning";
const progress = (row: CrowdAirport) => row.target > 0 ? Math.max(0, Math.min(100, Math.round(row.joined * 100 / row.target))) : 0;
function formatTime(value?: string) {
  const timestamp = value ? Date.parse(value) : NaN;
  return Number.isFinite(timestamp) ? new Date(timestamp).toLocaleString("zh-CN", { hour12: false }) : "—";
}
function validUrl(value: string) {
  if (!/^https?:\/\/\S+$/i.test(value)) return "";
  try { const url = new URL(value); return ["http:", "https:"].includes(url.protocol) ? url.href : ""; } catch { return ""; }
}
function operationError(error: unknown, fallback: string) {
  const code = error instanceof Error ? error.message : "";
  if (code === "forbidden") adminRole.value = "";
  const messages: Record<string, string> = {
    forbidden: "当前账号没有众筹管理权限，请刷新权限后重试。",
    not_found: "该众筹项目不存在，请刷新列表。",
    bad_request: "提交内容有误，请检查表单后重试。",
    invalid_reason: "请填写 1 至 300 字符的归档理由。",
    rate_limited: "操作过于频繁，请稍后重试。",
  };
  return messages[code] || fallback;
}

async function load() {
  const request = ++listRequest;
  loading.value = true;
  listError.value = "";
  try {
    const result = await adminPost<PageResult<CrowdAirport>>("crowd-airports-v2", {
      q: activeSearch.value, status: status.value, archived: archived.value, sort: sort.value,
      limit: limit.value, offset: offset.value,
    });
    if (disposed || request !== listRequest) return;
    const count = Math.max(0, Number(result.total) || 0);
    const lastOffset = Math.max(0, Math.ceil(count / limit.value) - 1) * limit.value;
    if (offset.value > lastOffset) { offset.value = lastOffset; await load(); return; }
    rows.value = result.items || [];
    if (detailRow.value) {
      const current = rows.value.find((item) => item.id === detailRow.value?.id);
      if (current) detailRow.value = current;
    }
    total.value = count;
  } catch {
    if (disposed || request !== listRequest) return;
    rows.value = [];
    total.value = 0;
    offset.value = 0;
    listError.value = "众筹列表读取失败，请重试。";
  } finally { if (!disposed && request === listRequest) loading.value = false; }
}
async function loadPermission() {
  const request = ++permissionRequest;
  permissionLoading.value = true;
  permissionError.value = "";
  adminRole.value = "";
  try {
    const result = await adminPost<AdminMe>("admin-me");
    if (!disposed && request === permissionRequest) adminRole.value = result.role;
  } catch {
    if (!disposed && request === permissionRequest) permissionError.value = "管理权限读取失败，暂时仅可查看；请点击刷新重试。";
  } finally { if (!disposed && request === permissionRequest) permissionLoading.value = false; }
}
function refresh() { void load(); void loadPermission(); }
function filterNow() { offset.value = 0; void load(); }
function searchNow() { activeSearch.value = search.value.trim(); filterNow(); }
function changeLimit(value: number) { limit.value = value; offset.value = 0; void load(); }
function changePage(value: number) {
  const nextOffset = (value - 1) * limit.value;
  if (offset.value === nextOffset) return;
  offset.value = nextOffset;
  void load();
}
function openDetail(row: CrowdAirport) { detailRow.value = row; detailVisible.value = true; }
function openEdit(row: CrowdAirport) {
  if (busy.value || !canManage.value) return;
  editing.value = row;
  detailVisible.value = false;
  saveError.value = "";
  Object.assign(form, {
    name: row.name, url: row.url, share: row.share, summary: row.summary,
    target: row.target, status: row.status, period: row.period, total_price: row.total_price ?? undefined, details: row.details,
  });
  dialogVisible.value = true;
  void nextTick(() => formRef.value?.clearValidate());
}

async function save() {
  const row = editing.value;
  if (!row || busy.value || !canManage.value) return;
  saving.value = true;
  saveError.value = "";
  try {
    const valid = await formRef.value?.validate().catch(() => false);
    if (!valid || disposed) return;
    const result = await adminPost<{ ok: boolean }>("crowd-airport-save", {
      id: row.id, ...form, name: form.name.trim(), url: form.url.trim(), share: form.share.trim(),
      summary: form.summary.trim(), details: form.details.trim(), total_price: form.total_price ?? null,
    });
    if (!result.ok) throw new Error("save_failed");
    if (disposed) return;
    dialogVisible.value = false;
    ElMessage.success("众筹项目已保存");
    await load();
  } catch (error) {
    if (disposed) return;
    saveError.value = operationError(error, "保存失败，请稍后重试。");
    ElMessage.error(saveError.value);
  } finally { if (!disposed) saving.value = false; }
}

async function archiveRow(row: CrowdAirport) {
  if (busy.value || !canManage.value) return;
  actingId.value = row.id;
  try {
    const confirmation = await ElMessageBox.prompt(`归档「${row.name}」？数据与认筹记录会保留，客户端将无法继续访问该项目。`, "归档众筹", {
      type: "warning", confirmButtonText: "确认归档", cancelButtonText: "取消", inputPlaceholder: "归档理由（必填，最多 300 字符）", inputType: "textarea",
      inputValidator: (value) => { const reason = (value || "").trim(); return Boolean(reason) && reason.length <= 300 || "请填写 1 至 300 字符的归档理由"; },
    }).catch(() => null);
    if (!confirmation || disposed || !canManage.value) return;
    const result = await adminPost<{ ok: boolean }>("crowd-airport-archive", { id: row.id, reason: confirmation.value.trim() });
    if (!result.ok) throw new Error("archive_failed");
    if (disposed) return;
    if (detailRow.value?.id === row.id) detailVisible.value = false;
    ElMessage.success("众筹项目已归档，认筹记录已保留");
    await load();
  } catch (error) {
    if (!disposed) ElMessage.error(operationError(error, "归档失败，请稍后重试。"));
  } finally { if (!disposed) actingId.value = ""; }
}

async function restoreRow(row: CrowdAirport) {
  if (busy.value || !canManage.value) return;
  actingId.value = row.id;
  try {
    const confirmed = await ElMessageBox.confirm(`恢复「${row.name}」并重新显示给用户？`, "恢复众筹", {
      type: "warning", confirmButtonText: "确认恢复", cancelButtonText: "取消",
    }).then(() => true).catch(() => false);
    if (!confirmed || disposed || !canManage.value) return;
    const result = await adminPost<{ ok: boolean }>("crowd-airport-restore", { id: row.id, reason: "恢复众筹" });
    if (!result.ok) throw new Error("restore_failed");
    if (disposed) return;
    if (detailRow.value?.id === row.id) detailVisible.value = false;
    ElMessage.success("众筹项目已恢复");
    await load();
  } catch (error) {
    if (!disposed) ElMessage.error(operationError(error, "恢复失败，请稍后重试。"));
  } finally { if (!disposed) actingId.value = ""; }
}

onMounted(refresh);
onUnmounted(() => { disposed = true; listRequest++; permissionRequest++; });
</script>

<style scoped>
.crowd-alert { margin-bottom: 14px; }
.crowd-search { width: min(280px, 100%); }
.field-note { margin-left: 12px; color: var(--el-text-color-secondary); font-size: 12px; }
.crowd-pager { justify-content: safe flex-end; margin-top: 16px; overflow-x: auto; }
.crowd-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.admin-sub { color: var(--el-text-color-secondary); font-size: 12px; }
.crowd-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.crowd-link { max-width: 100%; overflow-wrap: anywhere; }
.detail-edit { margin-top: 16px; }
</style>
