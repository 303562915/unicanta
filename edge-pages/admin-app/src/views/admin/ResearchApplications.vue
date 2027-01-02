<template>
  <section class="research-applications">
    <header class="toolbar">
      <h2>科研助手审核</h2>
      <el-button :icon="Refresh" :loading="loading" @click="load(page)">刷新</el-button>
    </header>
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
import { adminPost, type PageResult, type ResearchApplication, type ResearchDecision, type ResearchDetail } from "@/api/admin";

const pageSize = 20;
const rows = ref<ResearchApplication[]>([]);
const query = ref("");
const page = ref(1);
const total = ref(0);
const loading = ref(false);
const error = ref("");
let activeQuery = "";
let listRequest = 0;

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

onMounted(() => { void load(1); });
onDeactivated(clearApplication);
onBeforeUnmount(clearApplication);
</script>

<style scoped>
.research-applications { min-width: 0; padding: 14px 8px 20px; color: var(--el-text-color-primary); }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 12px; }
.toolbar h2 { margin: 0 auto 0 0; font-size: 18px; }
.toolbar .el-input { width: min(100%, 280px); }
.muted { font-size: 13px; color: var(--el-text-color-secondary); overflow-wrap: anywhere; }
.pager { margin-top: 14px; overflow-x: auto; }
:deep(.el-table .cell) { overflow-wrap: anywhere; }
</style>
