<template>
  <section class="bug-reports">
    <header class="page-head">
      <h2>软件反馈</h2>
      <el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button>
    </header>
    <el-alert v-if="listError" :title="listError" type="error" show-icon :closable="false" />
    <el-card shadow="never">
      <div class="toolbar">
        <el-select v-model="filter" aria-label="反馈状态" class="status-select" @change="searchNow">
          <el-option label="全部状态" value="all" />
          <el-option v-for="(entry, value) in statuses" :key="value" :label="entry.label" :value="value" />
        </el-select>
        <el-input
          v-model="query"
          class="search-input"
          aria-label="搜索反馈"
          placeholder="标题、描述或 ID"
          :maxlength="80"
          clearable
          @keyup.enter="searchNow"
          @clear="searchNow"
        />
        <el-button type="primary" :icon="Search" @click="searchNow">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" row-key="id" stripe :empty-text="listError ? '读取失败' : '暂无反馈'">
        <el-table-column prop="id" label="反馈 ID" width="95" />
        <el-table-column prop="title" label="标题" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="105">
          <template #default="{ row }">
            <el-tag :type="statuses[row.status as BugReportStatus].tone">{{ statuses[row.status as BugReportStatus].label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="user_id" label="用户 ID" min-width="100" show-overflow-tooltip />
        <el-table-column label="提交时间" min-width="165">
          <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="92" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row.id)">查看详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="total > 0" class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="pageSize"
          :current-page="page"
          :pager-count="5"
          @current-change="changePage"
        />
      </div>
    </el-card>

    <el-drawer v-model="detailOpen" title="反馈详情" size="min(680px, 94vw)">
      <div v-loading="detailLoading" class="detail-content">
        <el-alert v-if="detailError" :title="detailError" type="error" show-icon :closable="false" />
        <el-button v-if="detailError" class="retry" @click="loadDetail">重试</el-button>
        <template v-if="detail">
          <h3 class="report-title">{{ detail.title }}</h3>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="反馈 ID">{{ detail.id }}</el-descriptions-item>
            <el-descriptions-item label="用户 ID">{{ detail.user_id }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="statuses[detail.status].tone">{{ statuses[detail.status].label }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="提交时间">{{ formatTime(detail.created_at) }}</el-descriptions-item>
            <el-descriptions-item label="最近更新">{{ formatTime(detail.updated_at) }}</el-descriptions-item>
          </el-descriptions>

          <h3 class="detail-heading">问题描述</h3>
          <p class="report-body">{{ detail.body }}</p>
          <div v-if="images.length">
            <h3 class="detail-heading">截图</h3>
            <ul class="image-links">
              <li v-for="(url, index) in images" :key="url">
                <a :href="url" target="_blank" rel="noopener noreferrer">查看截图 {{ index + 1 }}（新标签页）</a>
              </li>
            </ul>
          </div>

          <template v-if="canUpdate">
            <h3 class="detail-heading">更新状态</h3>
            <el-alert v-if="saveError" :title="saveError" type="error" show-icon :closable="false" />
            <div class="status-form">
              <el-select v-model="nextStatus" class="status-select" aria-label="新状态" :disabled="saving">
                <el-option v-for="(entry, value) in statuses" :key="value" :label="entry.label" :value="value" />
              </el-select>
              <el-button type="primary" :loading="saving" :disabled="nextStatus === detail.status" @click="saveStatus">
                保存状态
              </el-button>
            </div>
          </template>
        </template>
      </div>
    </el-drawer>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminPost, type AdminMe, type BugReport, type BugReportStatus, type PageResult } from "@/api/admin";

const statuses = {
  pending: { label: "待处理", tone: "warning" },
  accepted: { label: "已采用", tone: "primary" },
  fixed: { label: "已修复", tone: "success" },
  rejected: { label: "未采用", tone: "info" },
} as const satisfies Record<BugReportStatus, { label: string; tone: string }>;

const screenshotUrl = /^https:\/\/cloudflare-imgbed-erh\.pages\.dev\/file\/unicanta\/bug-feedback\/[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}\/[a-f0-9]{64}\.(?:jpg|png|gif|webp)$/;
const dateFormat = new Intl.DateTimeFormat("zh-CN", { dateStyle: "short", timeStyle: "short" });
const pageSize = 20;
const rows = ref<BugReport[]>([]);
const total = ref(0);
const page = ref(1);
const query = ref("");
const activeQuery = ref("");
const filter = ref<BugReportStatus | "all">("all");
const loading = ref(false);
const listError = ref("");
let listRequest = 0;

const canUpdate = ref(false);
const detailOpen = ref(false);
const detail = ref<BugReport | null>(null);
const detailId = ref("");
const detailLoading = ref(false);
const detailError = ref("");
const nextStatus = ref<BugReportStatus>("pending");
const saving = ref(false);
const saveError = ref("");
let detailRequest = 0;

const images = computed(() => detail.value?.images.filter((url) => screenshotUrl.test(url)) ?? []);

function formatTime(value: string) {
  const timestamp = Date.parse(value);
  return Number.isFinite(timestamp) ? dateFormat.format(timestamp) : "—";
}

async function load() {
  const request = ++listRequest;
  loading.value = true;
  listError.value = "";
  try {
    const result = await adminPost<PageResult<BugReport>>("bug-reports-list", {
      status: filter.value,
      q: activeQuery.value,
      limit: pageSize,
      offset: (page.value - 1) * pageSize,
    });
    if (request !== listRequest) return;
    const lastPage = Math.max(1, Math.ceil(result.total / pageSize));
    if (page.value > lastPage) {
      await changePage(lastPage);
      return;
    }
    rows.value = result.items;
    total.value = result.total;
  } catch {
    if (request !== listRequest) return;
    rows.value = [];
    total.value = 0;
    listError.value = "反馈列表读取失败，请重试。";
  } finally {
    if (request === listRequest) loading.value = false;
  }
}

function changePage(value: number) {
  page.value = value;
  return load();
}

function searchNow() {
  activeQuery.value = query.value.trim();
  void changePage(1);
}

function openDetail(id: string) {
  detailId.value = id;
  saveError.value = "";
  detailOpen.value = true;
  void loadDetail();
}

async function loadDetail() {
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = "";
  detail.value = null;
  try {
    const report = await adminPost<BugReport>("bug-report-detail", { id: detailId.value });
    if (request !== detailRequest) return;
    detail.value = report;
    nextStatus.value = report.status;
  } catch {
    if (request === detailRequest) detailError.value = "反馈详情读取失败，请重试。";
  } finally {
    if (request === detailRequest) detailLoading.value = false;
  }
}

async function saveStatus() {
  const current = detail.value;
  if (!current || saving.value || !canUpdate.value || nextStatus.value === current.status) return;
  const request = detailRequest;
  saving.value = true;
  saveError.value = "";
  try {
    const result = await adminPost<{ ok: boolean; item: BugReport }>("bug-report-status", {
      id: current.id,
      status: nextStatus.value,
      expected_status: current.status,
    });
    if (!result.ok) throw new Error("save_failed");
    if (request === detailRequest) {
      detail.value = result.item;
      nextStatus.value = result.item.status;
    }
    ElMessage.success("状态已更新");
    await load();
  } catch (error) {
    const code = error instanceof Error ? error.message : "";
    if (code === "status_conflict") {
      if (request === detailRequest) {
        saveError.value = "状态已被其他管理员更新，请查看当前状态后再操作。";
        await loadDetail();
      }
      await load();
    } else if (code === "forbidden") {
      canUpdate.value = false;
      ElMessage.error("当前账号没有更新反馈状态的权限。");
    } else if (request === detailRequest) {
      saveError.value = "状态保存失败，请重试。";
    }
  } finally {
    saving.value = false;
  }
}

function refresh() {
  void load();
  void adminPost<AdminMe>("admin-me")
    .then(({ role }) => { canUpdate.value = ["superadmin", "content", "system"].includes(role); })
    .catch(() => {
      canUpdate.value = false;
      ElMessage.error("反馈管理权限读取失败，请刷新页面。");
    });
}

onMounted(refresh);
</script>

<style scoped>
.bug-reports { min-width: 0; padding: 14px 8px 20px; }
.page-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin: 0 0 12px; }
.page-head h2 { margin: 0; font-size: 18px; }
.toolbar, .status-form { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.toolbar { margin-bottom: 12px; }
.status-form, .retry { margin-top: 10px; }
.status-select { width: 140px; }
.search-input { width: min(260px, 100%); }
.pager { display: flex; justify-content: safe flex-end; margin-top: 16px; overflow-x: auto; }
.detail-content { min-height: 80px; }
.report-title { margin: 0 0 14px; overflow-wrap: anywhere; }
.detail-heading { margin: 16px 0 8px; font-size: 14px; }
.report-body { margin: 0; padding: 12px; background: var(--el-fill-color-light); border-radius: 6px; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
.image-links { display: flex; flex-wrap: wrap; gap: 8px 16px; margin: 0; padding: 0; list-style: none; }
.image-links a { color: var(--el-color-primary); text-decoration: underline; }
</style>
