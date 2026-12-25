<template>
  <div class="admin-page">
    <header class="admin-page__head">
      <div>
        <h2>机场管理</h2>
        <p>管理机场条目，支持新增、编辑、复制与调整顺序</p>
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
        <div class="admin-toolbar__spacer"></div>
        <el-button type="primary" :icon="Plus" @click="openCreate">添加机场</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" stripe>
        <el-table-column label="排序" width="70">
          <template #default="scope">{{ scope.$index + 1 }}</template>
        </el-table-column>
        <el-table-column prop="id" label="ID" width="170" />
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
        <el-table-column label="点赞 / 踩" width="150" align="center">
          <template #default="scope">
            <span>{{ scope.row.agrees ?? 0 }} / {{ scope.row.disagrees ?? 0 }}</span>
            <el-button link type="primary" @click="openVotes(scope.row)">编辑</el-button>
          </template>
        </el-table-column>
        <el-table-column label="审核" width="130">
          <template #default="scope">
            <el-switch
              :model-value="Boolean(scope.row.approved)"
              inline-prompt
              active-text="已审"
              inactive-text="待审"
              @change="onApproveChange(scope.row, $event)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="scope">
            <el-button v-if="!search" link :disabled="scope.$index === 0" @click="move(scope.row, -1)">上移</el-button>
            <el-button v-if="!search" link :disabled="scope.$index === rows.length - 1" @click="move(scope.row, 1)">下移</el-button>
            <el-button link type="primary" @click="openEdit(scope.row)">编辑</el-button>
            <el-button link type="primary" @click="copyRow(scope.row)">复制</el-button>
          </template>
        </el-table-column>
      </el-table>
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
        <el-form-item label="官网地址">
          <el-input v-model="form.url" placeholder="https://..." />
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
        <el-form-item label="作者 ID">
          <el-input v-model="form.author_id" placeholder="作者身份 ID" />
        </el-form-item>
        <el-form-item label="详情 JSON">
          <el-input v-model="form.detail_json" type="textarea" :rows="5" placeholder='{"price":"..."}' />
        </el-form-item>
        <el-form-item label="审核状态">
          <el-switch v-model="form.approved" active-text="已通过" inactive-text="待审核" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="votesDialogVisible" title="编辑点赞 / 踩" width="420px" :close-on-click-modal="false">
      <el-form label-width="80px">
        <el-form-item label="机场">
          <span>{{ votesForm.name }}</span>
        </el-form-item>
        <el-form-item label="点赞">
          <el-input-number v-model="votesForm.agrees" :min="0" :max="1000000000" />
        </el-form-item>
        <el-form-item label="踩">
          <el-input-number v-model="votesForm.disagrees" :min="0" :max="1000000000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="votesDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="votesSaving" @click="saveVotes">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Plus, Refresh, Search } from "@element-plus/icons-vue";
import { adminApi, type AirportItem } from "../../api/admin";

const loading = ref(false);
const saving = ref(false);
const search = ref("");
const rows = ref<AirportItem[]>([]);
const dialogVisible = ref(false);
const editingId = ref("");
const votesDialogVisible = ref(false);
const votesSaving = ref(false);
const votesForm = reactive({ id: "", name: "", agrees: 0, disagrees: 0 });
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
  detail_json: "{}",
});

const kindLabel = (kind: string) => ({ airport: "机场", self: "自建", residential: "住宅" }[kind] || kind || "机场");

function prettyJson(value?: string) {
  try {
    return JSON.stringify(JSON.parse(value || "{}"), null, 2);
  } catch {
    return value || "{}";
  }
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

function registerUrl(row: AirportItem) {
  return catalogSignups.value[String(row.name || "").trim().toLowerCase()] || row.url || "";
}

async function load() {
  await run(async () => {
    const [catalog, list] = await Promise.all([loadCatalogSignups(), adminApi.airports(search.value)]);
    catalogSignups.value = catalog;
    rows.value = list;
  });
}

function openCreate() {
  editingId.value = "";
  Object.assign(form, {
    name: "",
    kind: "airport",
    url: "",
    subscribe_url: "",
    summary: "",
    author: "管理员",
    author_id: "admin",
    approved: true,
    detail_json: "{}",
  });
  dialogVisible.value = true;
}

function openEdit(row: AirportItem) {
  editingId.value = String(row.id);
  Object.assign(form, {
    name: row.name || "",
    kind: row.kind || "airport",
    url: row.url || "",
    subscribe_url: row.subscribe_url || "",
    summary: row.summary || "",
    author: row.author || "",
    author_id: row.author_id || "admin",
    approved: Boolean(row.approved),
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
    await adminApi.saveAirport({ ...form, id: editingId.value || undefined });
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

function openVotes(row: AirportItem) {
  votesForm.id = String(row.id);
  votesForm.name = row.name || "";
  votesForm.agrees = Number(row.agrees ?? 0);
  votesForm.disagrees = Number(row.disagrees ?? 0);
  votesDialogVisible.value = true;
}

async function saveVotes() {
  votesSaving.value = true;
  try {
    await adminApi.setAirportVotes(votesForm.id, votesForm.agrees, votesForm.disagrees);
    ElMessage.success("点赞 / 踩已更新");
    votesDialogVisible.value = false;
    await load();
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : "保存失败");
  } finally {
    votesSaving.value = false;
  }
}

function onApproveChange(row: AirportItem, value: unknown) {
  toggleApproved(row, Boolean(value));
}

async function move(row: AirportItem, delta: number) {
  if (search.value) return;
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

:deep(.el-table .cell) {
  line-height: 1.55;
}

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
