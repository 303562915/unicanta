<template>
  <section class="research-applications">
    <header class="toolbar">
      <h2>科研助手审核</h2>
      <el-button :icon="Refresh" :loading="loading || configLoading || permissionLoading" :disabled="configSaving" @click="refresh">刷新</el-button>
    </header>
    <el-card class="entry-config" shadow="never" aria-labelledby="research-entry-config-title">
      <div class="config-heading">
        <div>
          <h3 id="research-entry-config-title">机场入口准入限制</h3>
          <p class="muted">关闭时正常打开「机场」；开启时，未达标用户显示「机场 · 未开通」，已满足签到、积分、邀请码或审核条件的用户可正常进入。</p>
        </div>
        <el-switch
          v-if="entryConfig" :model-value="entryConfig.restricted" :loading="configSaving"
          :disabled="!entryConfig || configLoading || permissionLoading || configSaving || !canManageConfig"
          active-text="限制准入" inactive-text="正常开放" aria-label="机场入口准入限制"
          @change="saveEntryConfig"
        />
        <span v-else class="muted">{{ configLoading ? "读取中…" : "状态不可用" }}</span>
      </div>
      <p class="config-state" role="status" aria-live="polite">
        <template v-if="configLoading">正在读取当前入口状态…</template>
        <template v-else-if="configSaving">正在保存入口状态，请稍候…</template>
        <template v-else-if="entryConfig">
          当前：<strong>{{ entryConfig.restricted ? "已开启准入限制" : "正常开放机场" }}</strong>
          <span v-if="entryConfig.updated_at" class="muted"> · 更新于 {{ formatTime(entryConfig.updated_at) }}</span>
        </template>
        <template v-else>当前状态未知，暂时无法操作。</template>
      </p>
      <p class="muted">仅超级管理员和系统管理员可修改；临时正常开放不会为未达标账号授予发出个人邀请码的资格。</p>
      <el-alert v-if="configError || configSaveError || permissionError" :title="configSaveError || configError || permissionError" type="error" show-icon :closable="false" />
    </el-card>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-card v-else shadow="never">
      <div class="toolbar">
        <el-input
          v-model="query" clearable maxlength="80" placeholder="昵称、用户 ID 或申请 ID" aria-label="查询待审核申请"
          @keyup.enter="search" @clear="search"
        />
        <el-button type="primary" :icon="Search" @click="search">查询</el-button>
        <span class="muted">待审核 {{ total }} 条</span>
      </div>
      <el-table v-loading="loading" :data="rows" row-key="id" stripe empty-text="暂无待审核申请">
        <el-table-column label="申请人" min-width="148">
          <template #default="{ row }">
            {{ row.display_name || "未设置昵称" }}
            <div class="muted">#{{ row.owner }}</div>
          </template>
        </el-table-column>
        <el-table-column label="提交时间" width="176">
          <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
        </el-table-column>
        <el-table-column prop="id" label="申请 ID" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="openApplication(row)">查看并审核</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        class="pager" hide-on-single-page layout="prev, pager, next" :pager-count="5"
        :total="total" :page-size="pageSize" :current-page="page" @current-change="load"
      />
    </el-card>

    <el-drawer
      :model-value="!!selected" title="科研助手申请" size="min(740px, 96vw)" destroy-on-close
      :close-on-click-modal="!reviewing" :close-on-press-escape="!reviewing" :show-close="!reviewing"
      @close="clearApplication"
    >
      <template v-if="selected">
        <strong>{{ selected.display_name || "未设置昵称" }} #{{ selected.owner }}</strong>
        <p class="muted">{{ formatTime(selected.created_at) }} · {{ selected.id }}</p>
        <p>请核对应用名称和包名，确认申请人是否安装了相关海外应用。审核后将删除本次清单。</p>
        <div class="toolbar">
          <el-input v-model="appQuery" clearable placeholder="搜索应用名称或包名" aria-label="筛选非系统应用" :prefix-icon="Search" />
          <span v-if="detail" class="muted">匹配 {{ filteredApps.length }} / {{ detail.apps.length }} 款</span>
        </div>
        <el-table v-loading="!detail" :data="visibleApps" stripe empty-text="没有匹配的应用">
          <el-table-column prop="name" label="应用名称" min-width="108" />
          <el-table-column prop="packageName" label="包名" min-width="150" />
        </el-table>
        <el-pagination
          v-model:current-page="appPage" class="pager" hide-on-single-page layout="prev, pager, next"
          :pager-count="5" :total="filteredApps.length" :page-size="pageSize"
        />
      </template>
      <template #footer>
        <el-button :disabled="reviewing" @click="clearApplication">关闭</el-button>
        <el-button type="danger" plain :disabled="!detail || reviewing" @click="review('reject')">驳回</el-button>
        <el-button type="primary" :disabled="!detail || reviewing" @click="review('approve')">通过</el-button>
      </template>
    </el-drawer>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, onMounted, ref, shallowRef, watch } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminPost, type AdminMe, type PageResult, type ResearchApplication, type ResearchDecision, type ResearchDetail, type ResearchEntryConfig } from "@/api/admin";

const pageSize = 20;
const rows = ref<ResearchApplication[]>([]);
const query = ref("");
const page = ref(1);
const total = ref(0);
const loading = ref(false);
const error = ref("");
let activeQuery = "";
let listRequest = 0;
const entryConfig = shallowRef<ResearchEntryConfig | null>(null);
const configLoading = ref(false);
const configSaving = ref(false);
const configError = ref("");
const configSaveError = ref("");
const adminRole = ref("");
const permissionLoading = ref(false);
const permissionError = ref("");
const canManageConfig = computed(() => ["superadmin", "system"].includes(adminRole.value));
let configRequest = 0;
let permissionRequest = 0;
let disposed = false;

const selected = shallowRef<ResearchApplication | null>(null);
const detail = shallowRef<ResearchDetail | null>(null);
const appQuery = ref("");
const appPage = ref(1);
const reviewing = ref(false);
const filteredApps = computed(() => {
  const apps = detail.value?.apps ?? [];
  const keyword = appQuery.value.trim().toLowerCase();
  if (!keyword) return apps;
  return apps.filter(app => app.name.toLowerCase().includes(keyword) || app.packageName.toLowerCase().includes(keyword));
});
const visibleApps = computed(() => filteredApps.value.slice((appPage.value - 1) * pageSize, appPage.value * pageSize));
watch(appQuery, () => { appPage.value = 1; });

function formatTime(value: string) {
  return new Date(value).toLocaleString("zh-CN", { hour12: false });
}

function errorMessage(cause: unknown) {
  const code = cause instanceof Error ? cause.message : "";
  if (code === "forbidden") return "仅超级管理员和机场管理员可审核科研助手申请。";
  if (code === "application_not_pending") return "申请已处理或已被新申请替换，请查看最新队列。";
  if (code === "invalid_apps") return "无法读取该申请的应用清单，请稍后重试。";
  return "请求失败，请刷新后重试。";
}

function search() {
  activeQuery = query.value.trim();
  void load(1);
}

function validEntryConfig(value: ResearchEntryConfig): boolean {
  return !!value && typeof value.restricted === "boolean" &&
    (value.updated_at === null || typeof value.updated_at === "string");
}

async function loadEntryConfig() {
  const request = ++configRequest;
  configLoading.value = true;
  configError.value = "";
  try {
    const result = await adminPost<ResearchEntryConfig>("research-entry-config");
    if (!validEntryConfig(result)) throw new Error("invalid_config");
    if (!disposed && request === configRequest) entryConfig.value = result;
  } catch (cause) {
    if (disposed || request !== configRequest) return;
    entryConfig.value = null;
    configError.value = cause instanceof Error && cause.message === "forbidden"
      ? "当前账号无权查看机场入口配置。"
      : "机场入口状态读取失败，请刷新重试。";
  } finally {
    if (!disposed && request === configRequest) configLoading.value = false;
  }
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
    if (!disposed && request === permissionRequest) permissionError.value = "管理权限读取失败，暂时仅可查看，请刷新重试。";
  } finally {
    if (!disposed && request === permissionRequest) permissionLoading.value = false;
  }
}

async function saveEntryConfig(value: string | number | boolean) {
  if (typeof value !== "boolean" || !entryConfig.value || configLoading.value || configSaving.value || !canManageConfig.value) return;
  if (value === entryConfig.value.restricted) return;
  configSaving.value = true;
  configSaveError.value = "";
  try {
    const result = await adminPost<ResearchEntryConfig>("research-entry-config-save", { restricted: value });
    if (!validEntryConfig(result) || result.restricted !== value) throw new Error("invalid_config");
    if (disposed) return;
    entryConfig.value = result;
    ElMessage.success(value ? "已开启机场准入限制" : "机场已正常开放");
  } catch (cause) {
    if (disposed) return;
    const forbidden = cause instanceof Error && cause.message === "forbidden";
    if (forbidden) adminRole.value = "";
    configSaveError.value = forbidden
      ? "保存失败：仅超级管理员和系统管理员可修改机场入口。"
      : "保存结果未确认，已重新请求当前状态；请核对后重试。";
    await loadEntryConfig();
  } finally {
    if (!disposed) configSaving.value = false;
  }
}

function refresh() {
  if (configSaving.value) return;
  configSaveError.value = "";
  void load(page.value);
  void loadEntryConfig();
  void loadPermission();
}

async function load(targetPage: number) {
  const request = ++listRequest;
  loading.value = true;
  error.value = "";
  try {
    const result = await adminPost<PageResult<ResearchApplication>>("research-applications", {
      q: activeQuery, limit: pageSize, offset: (targetPage - 1) * pageSize,
    });
    if (request !== listRequest) return;
    const lastPage = Math.max(1, Math.ceil(result.total / pageSize));
    if (targetPage > lastPage) {
      void load(lastPage);
      return;
    }
    rows.value = result.items;
    total.value = result.total;
    page.value = targetPage;
  } catch (cause) {
    if (request !== listRequest) return;
    rows.value = [];
    total.value = 0;
    error.value = errorMessage(cause);
  } finally {
    if (request === listRequest) loading.value = false;
  }
}

function clearApplication() {
  selected.value = null;
  detail.value = null;
  appQuery.value = "";
  appPage.value = 1;
}

function handleFailure(cause: unknown) {
  clearApplication();
  ElMessage.error(errorMessage(cause));
  void load(page.value);
}

async function openApplication(row: ResearchApplication) {
  clearApplication();
  selected.value = row;
  try {
    const result = await adminPost<ResearchDetail>("research-application-detail", { id: row.id });
    if (selected.value?.id !== row.id) return;
    if (result.id !== row.id || !Array.isArray(result.apps) || !result.apps.length) throw new Error("invalid_apps");
    detail.value = result;
  } catch (cause) {
    if (selected.value?.id === row.id) handleFailure(cause);
  }
}

async function review(action: ResearchDecision) {
  const row = selected.value;
  if (!row || detail.value?.id !== row.id || reviewing.value) return;
  const label = action === "approve" ? "通过" : "驳回";
  reviewing.value = true;
  try {
    await ElMessageBox.confirm(
      `确认${label}用户 #${row.owner} 的申请并删除清单？`,
      "确认审核结果", { confirmButtonText: label, cancelButtonText: "取消", type: "warning" },
    );
    if (selected.value?.id !== row.id) return;
    const result = await adminPost<{ ok: boolean; id: string; status: string }>("research-application-review", { id: row.id, action });
    const expectedStatus = action === "approve" ? "approved" : "rejected";
    if (!result.ok || result.id !== row.id || result.status !== expectedStatus) throw new Error("invalid_review_result");
    clearApplication();
    ElMessage.success(`申请已${label}`);
    void load(page.value);
  } catch (cause) {
    if (cause !== "cancel" && cause !== "close") handleFailure(cause);
  } finally {
    reviewing.value = false;
  }
}

onMounted(refresh);
onDeactivated(clearApplication);
onBeforeUnmount(() => {
  disposed = true;
  configRequest++;
  permissionRequest++;
  clearApplication();
});
</script>

<style scoped>
.research-applications { min-width: 0; padding: 14px 8px 20px; color: var(--el-text-color-primary); }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 12px; }
.toolbar h2 { margin: 0 auto 0 0; font-size: 18px; }
.toolbar .el-input { width: min(100%, 280px); }
.entry-config { margin-bottom: 16px; }
.config-heading { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 14px; }
.config-heading > div { flex: 1 1 300px; }
.config-heading h3 { margin: 0 0 8px; font-size: 16px; }
.config-heading p { margin: 0; line-height: 1.7; }
.config-heading .el-switch { flex-shrink: 0; }
.config-state { margin: 14px 0 8px; font-size: 14px; }
.muted { font-size: 13px; color: var(--el-text-color-secondary); overflow-wrap: anywhere; }
.pager { margin-top: 14px; overflow-x: auto; }
:deep(.el-table .cell) { overflow-wrap: anywhere; }
</style>
