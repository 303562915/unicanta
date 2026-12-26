<template>
  <div class="admin-page">
    <header class="admin-page__head">
      <div>
        <h2>机场管理</h2>
        <p>默认按赞数降序，支持新增、编辑、复制与手动排序</p>
      </div>
      <el-button round :icon="Refresh" @click="load">刷新</el-button>
    </header>

    <el-card shadow="never" class="admin-card">
      <div class="admin-toolbar">
        <el-input
          v-model="search"
          clearable
          placeholder="搜索机场名称 / ID / 作者"
          style="width: 300px"
          @keyup.enter="load"
          @clear="load"
        />
        <el-button type="primary" :icon="Search" @click="load">搜索机场</el-button>
        <el-select v-model="filters.kind" clearable placeholder="类型" style="width: 110px" @change="load">
          <el-option label="机场" value="airport" /><el-option label="自建" value="self" /><el-option label="住宅" value="residential" />
        </el-select>
        <el-select v-model="filters.approved" clearable placeholder="审核状态" style="width: 130px" @change="load">
          <el-option label="已通过" value="1" /><el-option label="待审核" value="0" />
        </el-select>
        <el-select v-model="filters.has_invite" clearable placeholder="邀请链接" style="width: 130px" @change="load">
          <el-option label="有邀请链接" value="1" /><el-option label="无邀请链接" value="0" />
        </el-select>
        <el-select v-model="filters.source" clearable placeholder="来源" style="width: 120px" @change="load">
          <el-option label="本地" value="local" /><el-option label="快照" value="snapshot" />
        </el-select>
        <el-select v-model="sort" placeholder="排序" style="width: 130px" @change="load">
          <el-option label="按赞数" value="agrees" />
          <el-option label="按踩数" value="disagrees" />
          <el-option label="手动排序" value="order" />
          <el-option label="按名称" value="name" />
          <el-option label="最新创建" value="created_desc" />
        </el-select>
        <div class="admin-toolbar__spacer"></div>
        <el-button type="primary" :icon="Plus" @click="openCreate">添加机场</el-button>
      </div>

      <el-alert v-if="archiveError" :title="archiveError" type="error" show-icon />
      <el-table v-loading="loading" :data="rows" stripe>
        <el-table-column label="排序" width="70">
          <template #default="scope">{{ scope.$index + 1 }}</template>
        </el-table-column>
        <el-table-column prop="id" label="机场 ID" width="170" />
        <el-table-column label="机场名称" min-width="180">
          <template #default="scope">
            <strong>{{ scope.row.name }}</strong>
            <div class="admin-sub">{{ scope.row.author || '未知作者' }} <span v-if="scope.row.author_id">#{{ scope.row.author_id }}</span></div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="100">
          <template #default="scope">
            <el-tag effect="light">{{ kindLabel(scope.row.kind) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="注册链接" min-width="260">
          <template #default="scope">
            <el-link v-if="registerUrl(scope.row)" :href="registerUrl(scope.row)" target="_blank" type="primary">{{ registerUrl(scope.row) }}</el-link>
            <span v-else class="koi-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="订阅" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.has_subscription ? 'success' : 'info'" effect="light">
              {{ scope.row.has_subscription ? '已配置' : '无' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="点赞" width="80" align="center">
          <template #default="scope">{{ scope.row.agrees ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="踩" width="80" align="center">
          <template #default="scope">{{ scope.row.disagrees ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="操作" width="340" fixed="right">
          <template #default="scope">
            <el-switch
              v-if="hasInvite(scope.row)"
              :model-value="Boolean(scope.row.approved)"
              inline-prompt
              active-text="已审"
              inactive-text="待审"
              size="small"
              @change="onApproveChange(scope.row, $event)"
            />
            <el-tag v-else type="info" effect="light" size="small">未审核</el-tag>
            <el-button v-if="!hasFilter && sort === 'order'" link :disabled="scope.$index === 0" @click="move(scope.row, -1)">上移</el-button>
            <el-button v-if="!hasFilter && sort === 'order'" link :disabled="scope.$index === rows.length - 1" @click="move(scope.row, 1)">下移</el-button>
            <el-button link type="primary" @click="openEdit(scope.row)">编辑</el-button>
            <el-button link type="primary" @click="copyRow(scope.row)">复制</el-button>
            <el-button link type="warning" @click="archiveAirport(scope.row)">归档</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-divider />
      <div class="admin-card__title">
        <strong>已归档机场（软删除，可恢复；保留评价/投票/收藏关联）</strong>
        <el-button link type="primary" :loading="archiveLoading" @click="loadArchived">刷新归档</el-button>
      </div>
      <el-table v-loading="archiveLoading" :data="archivedRows" stripe>
        <el-table-column prop="id" label="机场 ID" width="170" />
        <el-table-column prop="name" label="机场名称" min-width="150" />
        <el-table-column prop="reason" label="归档理由" min-width="200" />
        <el-table-column label="归档时间" min-width="180"><template #default="scope">{{ formatTime(scope.row.archived_at) }}</template></el-table-column>
        <el-table-column label="操作" width="110">
          <template #default="scope"><el-button link type="success" :loading="restoreLoadingId === String(scope.row.id)" @click="restoreAirport(scope.row)">恢复</el-button></template>
        </el-table-column>
        <template #empty><el-empty description="没有归档机场" /></template>
      </el-table>
      <el-pagination v-if="archiveTotal > 0" class="archive-pager" layout="total, prev, pager, next" :total="archiveTotal" :page-size="archiveLimit" :current-page="Math.floor(archiveOffset / archiveLimit) + 1" @current-change="changeArchivePage" />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑机场' : '添加机场'" width="680px" :close-on-click-modal="false">
      <el-form label-width="92px">
        <el-form-item label="机场名称" required>
          <el-input v-model="form.name" maxlength="60" show-word-limit placeholder="机场名称" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="form.kind" style="width: 200px">
            <el-option label="机场" value="airport" />
            <el-option label="自建" value="self" />
            <el-option label="住宅" value="residential" />
          </el-select>
        </el-form-item>
        <el-form-item label="注册链接">
          <el-input v-model="form.url" placeholder="https://.../#/register?code=..." />
        </el-form-item>
        <el-form-item label="订阅链接">
          <el-input v-model="form.subscribe_url" placeholder="订阅链接或节点链接" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.summary" type="textarea" :rows="3" maxlength="400" show-word-limit placeholder="机场简介" />
        </el-form-item>
        <el-form-item label="作者">
          <el-input v-model="form.author" placeholder="作者显示名" />
        </el-form-item>
        <el-form-item label="作者 ID"><span class="admin-sub">{{ form.author_id || 'admin' }}（自动沿用）</span></el-form-item>
        <el-form-item label="点赞 / 踩">
          <el-input-number v-model="form.agrees" :min="0" :max="1000000000" />
          <span class="votes-sep">/</span>
          <el-input-number v-model="form.disagrees" :min="0" :max="1000000000" />
        </el-form-item>
        <el-form-item label="价格说明">
          <el-input v-model="form.price_text" placeholder="例如：月付 20 元，年付 200 元" />
        </el-form-item>
        <el-form-item label="详情补充">
          <el-input v-model="form.detail_text" type="textarea" :rows="3" placeholder="补充线路、倍率、流量等信息（可选）" />
        </el-form-item>
        <el-collapse class="advanced-detail"><el-collapse-item title="高级：原始详情 JSON（仅确需时展开）" name="raw">
          <el-input v-model="form.detail_json" type="textarea" :rows="5" placeholder='{"price":"..."}' @input="syncDetailFromRaw" />
        </el-collapse-item></el-collapse>
        <el-form-item label="审核状态">
          <el-switch v-model="form.approved" active-text="已通过" inactive-text="待审核" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Plus, Refresh, Search } from "@element-plus/icons-vue";
import { adminApi, adminPost, type AirportItem, type PageResult } from "../../api/admin";

const loading = ref(false);
const saving = ref(false);
const search = ref("");
const sort = ref("agrees");
const filters = reactive({ kind: "", approved: "", has_invite: "", source: "" });
const hasFilter = computed(() => Boolean(search.value || filters.kind || filters.approved || filters.has_invite || filters.source));
const rows = ref<AirportItem[]>([]);
const dialogVisible = ref(false);
const editingId = ref("");
const archivedRows = ref<AirportItem[]>([]);
const archiveTotal = ref(0);
const archiveOffset = ref(0);
const archiveLimit = 20;
const archiveLoading = ref(false);
const archiveError = ref("");
const restoreLoadingId = ref("");
const catalogSignups = ref<Record<string, string>>({});
const CATALOG_URLS = [
  "https://raw.githubusercontent.com/303562915/unicanta/master/site/airports/catalog.json",
  "https://cdn.jsdelivr.net/gh/303562915/unicanta@master/site/airports/catalog.json",
];

const form = reactive({
  name: "",
  kind: "airport",
  url: "",
  subscribe_url: "",
  summary: "",
  author: "管理员",
  author_id: "admin",
  approved: true,
  agrees: 0,
  disagrees: 0,
  detail_json: "{}",
  price_text: "",
  detail_text: "",
});

const kindLabel = (kind: string) => ({ airport: "机场", self: "自建", residential: "住宅" }[kind] || kind || "机场");
function formatTime(value?: string) { return value ? new Date(value).toLocaleString("zh-CN", { hour12: false }) : "—"; }

function prettyJson(value?: string) {
  try {
    return JSON.stringify(JSON.parse(value || "{}"), null, 2);
  } catch {
    return value || "{}";
  }
}
function syncDetailFromRaw() {
  try {
    const value: unknown = JSON.parse(form.detail_json || "{}");
    if (!value || typeof value !== "object" || Array.isArray(value)) return;
    const detail = value as Record<string, unknown>;
    form.price_text = String(detail.price ?? "");
    form.detail_text = String(detail.note ?? detail.description ?? "");
  } catch { /* 原始 JSON 未完成时不覆盖表单字段 */ }
}

async function run(action: () => Promise<void>) {
  loading.value = true;
  try {
    await action();
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : "请求失败");
  } finally {
    loading.value = false;
  }
}

async function loadCatalogSignups() {
  try {
    const fromServer = await adminApi.airportCatalogSignups();
    if (fromServer && Object.keys(fromServer).length > 0) return fromServer;
  } catch {
    // 后台接口失败时再试直接拉目录。
  }
  for (const url of CATALOG_URLS) {
    try {
      const response = await fetch(url);
      if (!response.ok) continue;
      const data = await response.json();
      const entries = Array.isArray(data?.entries) ? data.entries : [];
      const map: Record<string, string> = {};
      for (const entry of entries) {
        if (entry?.name && entry?.signupUrl) map[String(entry.name).trim().toLowerCase()] = String(entry.signupUrl);
      }
      return map;
    } catch {
      // 换下一个源；都失败时退回机场条目自己的 url。
    }
  }
  return {};
}

const INVITE_URL_RE = /([?&#](code|aff|invite|invite_code)=|\/i\/|\/r\/)/i;
function isInviteUrl(value?: string) {
  return INVITE_URL_RE.test(String(value || ""));
}

function hasInvite(row: AirportItem) {
  if (isInviteUrl(row.url)) return true;
  return Boolean(catalogSignups.value[String(row.name || "").trim().toLowerCase()]);
}

function registerUrl(row: AirportItem) {
  const own = String(row.url || "").trim();
  if (own && isInviteUrl(own)) return own;
  const catalog = catalogSignups.value[String(row.name || "").trim().toLowerCase()];
  if (catalog) return catalog;
  return own;
}

async function load() {
  await run(async () => {
    const payload: Record<string, unknown> = { q: search.value, sort: sort.value };
    for (const [key, value] of Object.entries(filters)) if (value) payload[key] = value;
    const catalog = await loadCatalogSignups();
    const all: AirportItem[] = [];
    for (let offset = 0; offset < 10000; offset += 200) {
      const page = await adminPost<PageResult<AirportItem>>("airports-v2", { ...payload, limit: 200, offset });
      all.push(...(page.items || []));
      if (!page.has_more) break;
    }
    catalogSignups.value = catalog;
    rows.value = all;
  });
  await loadArchived();
}

async function loadArchived() {
  archiveLoading.value = true; archiveError.value = "";
  try {
    const page = await adminPost<PageResult<AirportItem & { reason?: string; archived_at?: string }>>("airports-archived", {
      q: search.value, limit: archiveLimit, offset: archiveOffset.value,
    });
    archivedRows.value = page.items || [];
    archiveTotal.value = page.total ?? 0;
  } catch (error) {
    archiveError.value = error instanceof Error ? error.message : "归档列表读取失败";
    archivedRows.value = []; archiveTotal.value = 0;
  } finally { archiveLoading.value = false; }
}

function changeArchivePage(page: number) { archiveOffset.value = (page - 1) * archiveLimit; void loadArchived(); }

async function archiveAirport(row: AirportItem) {
  const reason = await ElMessageBox.prompt(`归档「${row.name}」？数据会保留，评价/投票/收藏关联不删除。`, "归档机场", {
    type: "warning", inputPlaceholder: "归档理由（必填）", inputValidator: (value) => Boolean(value.trim()) || "需要填写归档理由",
  }).catch(() => null);
  if (!reason) return;
  await run(async () => {
    await adminPost<{ ok: boolean }>("airport-soft-delete", { id: row.id, reason: reason.value.trim() });
    ElMessage.success("机场已归档"); await load();
  });
}

async function restoreAirport(row: AirportItem) {
  restoreLoadingId.value = String(row.id);
  try {
    await ElMessageBox.confirm(`恢复「${row.name}」并重新显示给用户？`, "恢复机场", { type: "warning" });
    await adminPost<{ ok: boolean }>("airport-restore", { id: row.id, reason: "恢复机场" });
    ElMessage.success("机场已恢复"); await load();
  } catch (error) {
    if (error instanceof Error && error.message) ElMessage.error(error.message);
  } finally { restoreLoadingId.value = ""; }
}

function openCreate() {
  editingId.value = "";
  form.price_text = ""; form.detail_text = "";
  Object.assign(form, {
    name: "",
    kind: "airport",
    url: "",
    subscribe_url: "",
    summary: "",
    author: "管理员",
    author_id: "admin",
    approved: true,
    agrees: 0,
    disagrees: 0,
    detail_json: "{}",
  });
  dialogVisible.value = true;
}

function openEdit(row: AirportItem) {
  editingId.value = String(row.id);
  const detail: Record<string, unknown> = (() => { try { const value: unknown = JSON.parse(String(row.detail_json || "{}")); return value && typeof value === "object" && !Array.isArray(value) ? value as Record<string, unknown> : {}; } catch { return {}; } })();
  form.price_text = String(detail.price ?? "");
  form.detail_text = String(detail.note ?? detail.description ?? "");
  Object.assign(form, {
    name: row.name || "",
    kind: row.kind || "airport",
    url: registerUrl(row),
    subscribe_url: row.subscribe_url || "",
    summary: row.summary || "",
    author: row.author || "",
    author_id: row.author_id || "admin",
    approved: Boolean(row.approved),
    agrees: Number(row.agrees ?? 0),
    disagrees: Number(row.disagrees ?? 0),
    detail_json: prettyJson(row.detail_json),
  });
  dialogVisible.value = true;
}

async function save() {
  if (!form.name.trim()) {
    ElMessage.warning("请填写机场名称");
    return;
  }
  saving.value = true;
  try {
    let detailJson = form.detail_json;
    try {
      const parsed: unknown = JSON.parse(detailJson || "{}");
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) throw new Error("详情必须是 JSON 对象");
      const details = parsed as Record<string, unknown>;
      if (form.price_text.trim()) details.price = form.price_text.trim(); else delete details.price;
      if (form.detail_text.trim()) { details.note = form.detail_text.trim(); delete details.description; } else { delete details.note; delete details.description; }
      detailJson = JSON.stringify(details);
    } catch {
      ElMessage.error("高级详情 JSON 格式无效"); return;
    }
    const airportPayload = {
      name: form.name, kind: form.kind, url: form.url, subscribe_url: form.subscribe_url,
      summary: form.summary, author: form.author, author_id: form.author_id,
      approved: form.approved, detail_json: detailJson,
    };
    const saved = await adminApi.saveAirport({ ...airportPayload, id: editingId.value || undefined });
    const id = editingId.value || String(saved?.id ?? "");
    if (id) await adminApi.setAirportVotes(id, form.agrees, form.disagrees);
    ElMessage.success(editingId.value ? "已更新" : "已添加");
    dialogVisible.value = false;
    await load();
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : "保存失败");
  } finally {
    saving.value = false;
  }
}

async function copyRow(row: AirportItem) {
  try {
    await ElMessageBox.confirm(`复制「${row.name}」为一个新机场？`, "复制机场", { type: "warning" });
  } catch {
    return;
  }
  await run(async () => {
    await adminApi.copyAirport(row.id);
    ElMessage.success("已复制");
    await load();
  });
}

async function toggleApproved(row: AirportItem, value: boolean) {
  await run(async () => {
    await adminApi.setAirportApproval(row.id, value);
    ElMessage.success(value ? "已设为已审核" : "已设为待审核");
    await load();
  });
}

function onApproveChange(row: AirportItem, value: unknown) {
  toggleApproved(row, Boolean(value));
}

async function move(row: AirportItem, delta: number) {
  if (hasFilter.value || sort.value !== "order") return;
  const index = rows.value.findIndex((item) => String(item.id) === String(row.id));
  const next = index + delta;
  if (index < 0 || next < 0 || next >= rows.value.length) return;
  const ids = rows.value.map((item) => String(item.id));
  [ids[index], ids[next]] = [ids[next], ids[index]];
  await run(async () => {
    await adminApi.saveAirportOrder(ids);
    ElMessage.success("顺序已保存");
    await load();
  });
}

function refreshHandler() {
  load();
}

onMounted(() => {
  window.addEventListener("koi-admin-refresh", refreshHandler);
  load();
});
onUnmounted(() => window.removeEventListener("koi-admin-refresh", refreshHandler));
</script>

<style lang="scss" scoped>
.admin-page {
  min-height: 100%;
  padding: 0 0 16px;
}

.admin-page__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin: 0;
  padding: 14px 12px 6px;
}

.admin-page__head h2 {
  margin: 0;
  color: var(--el-text-color-primary);
  font-size: 17px;
  font-weight: 600;
  line-height: 1.4;
}

.admin-page__head p {
  margin: 5px 0 0;
  color: var(--el-text-color-secondary);
  font-size: var(--koi-font-caption, 12px);
  line-height: 1.6;
}

.admin-card {
  margin: 10px 6px 0;
  border: 1px solid var(--koi-card-border, var(--el-border-color-light));
  border-radius: var(--koi-card-radius, 8px);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
}

.admin-card :deep(.el-card__body) {
  padding: 16px 20px 18px;
}

.admin-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
}

.admin-toolbar__spacer {
  flex: 1;
}

.admin-sub {
  margin-top: 3px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.votes-sep {
  margin: 0 8px;
  color: var(--el-text-color-secondary);
}

.admin-card :deep(.el-switch) {
  margin-right: 8px;
}

:deep(.el-table .cell) {
  line-height: 1.55;
}

.archive-pager { justify-content: flex-end; margin-top: 12px; }

@media (max-width: 600px) {
  .admin-page__head {
    align-items: stretch;
    flex-direction: column;
    padding: 12px 10px 6px;
  }

  .admin-toolbar :deep(.el-input) {
    width: 100% !important;
  }

  .admin-toolbar__spacer {
    display: none;
  }
}
</style>
