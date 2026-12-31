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
        <el-select v-model="deletedFilter" aria-label="删除状态" class="status-select" @change="searchNow">
          <el-option label="正常反馈" value="active" />
          <el-option label="已删除" value="deleted" />
          <el-option label="全部" value="all" />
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
            <el-tag v-if="row.deleted_at" type="danger">已删除</el-tag>
            <el-tag v-else :type="statuses[row.status as BugReportStatus].tone">{{ statuses[row.status as BugReportStatus].label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="user_id" label="用户 ID" min-width="100" show-overflow-tooltip />
        <el-table-column label="提交时间" min-width="165">
          <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button link type="primary" @click="openDetail(row.id)">查看详情</el-button>
              <el-button
                v-if="!row.deleted_at && canManage"
                link
                type="danger"
                :loading="actingId === row.id"
                @click="softDelete(row)"
              >删除</el-button>
              <el-button
                v-if="row.deleted_at && canManage"
                link
                type="primary"
                :loading="actingId === row.id"
                @click="restore(row)"
              >恢复</el-button>
              <el-button
                v-if="row.deleted_at && canPermanentDelete"
                link
                type="danger"
                :loading="actingId === row.id"
                @click="permanentDelete(row)"
              >永久删除</el-button>
            </div>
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
            <el-descriptions-item v-if="detail.deleted_at" label="删除时间">{{ formatTime(detail.deleted_at) }}</el-descriptions-item>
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

          <el-alert
            v-if="canUpdate && detail.deleted_at"
            class="deleted-tip"
            title="该反馈已删除，恢复后才能更新状态。"
            type="warning"
            show-icon
            :closable="false"
          />

          <h3 class="detail-heading">留言与回复</h3>
          <div v-if="detail.replies?.length" class="reply-list">
            <div v-for="reply in detail.replies" :key="reply.id" class="reply-item">
              <div class="reply-meta">{{ reply.authorName }} · {{ formatTime(reply.createdAt) }}</div>
              <p class="reply-body">{{ reply.body }}</p>
            </div>
          </div>
          <el-empty v-else description="暂无留言" :image-size="56" />
          <template v-if="canUpdate && !detail.deleted_at">
            <el-input
              v-model="replyBody"
              type="textarea"
              :rows="4"
              maxlength="4000"
              show-word-limit
              placeholder="给反馈用户留言，提交后会显示在客户端；若用户绑定了邮箱，也会收到邮件通知。"
              :disabled="replying"
            />
            <div class="reply-form">
              <el-button type="primary" :loading="replying" :disabled="!replyBody.trim()" @click="sendReply">发送回复</el-button>
            </div>
            <el-alert v-if="replyError" :title="replyError" type="error" show-icon :closable="false" />
          </template>

          <template v-if="canUpdate && !detail.deleted_at">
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
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import {
  adminPost,
  type AdminMe,
  type BugReport,
  type BugReportDeletedScope,
  type BugReportStatus,
  type PageResult,
} from "@/api/admin";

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
const deletedFilter = ref<BugReportDeletedScope>("active");
const loading = ref(false);
const listError = ref("");
let listRequest = 0;

const adminRole = ref("");
const canManage = computed(() => ["superadmin", "content", "system"].includes(adminRole.value));
const canUpdate = canManage;
const canPermanentDelete = computed(() => ["superadmin", "system"].includes(adminRole.value));
const detailOpen = ref(false);
const detail = ref<BugReport | null>(null);
const detailId = ref("");
const detailLoading = ref(false);
const detailError = ref("");
const nextStatus = ref<BugReportStatus>("pending");
const saving = ref(false);
const saveError = ref("");
const actingId = ref("");
const replyBody = ref("");
const replying = ref(false);
const replyError = ref("");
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
      deleted: deletedFilter.value,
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
  replyBody.value = "";
  replyError.value = "";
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

async function sendReply() {
  const current = detail.value;
  const body = replyBody.value.trim();
  if (!current || !body || replying.value || !canUpdate.value) return;
  replying.value = true;
  replyError.value = "";
  try {
    const result = await adminPost<{ ok: boolean; item: BugReport }>("bug-report-reply", { id: current.id, body });
    if (!result.ok) throw new Error("reply_failed");
    detail.value = result.item;
    replyBody.value = "";
    ElMessage.success("回复已发送，反馈用户可在客户端查看；已绑定邮箱的用户会收到邮件通知");
    await load();
  } catch (error) {
    const code = error instanceof Error ? error.message : "";
    replyError.value = code === "report_deleted"
      ? "该反馈已删除，请恢复后再回复。"
      : code === "forbidden" ? "当前账号没有回复反馈的权限。" : "回复发送失败，请重试。";
    ElMessage.error(replyError.value);
  } finally {
    replying.value = false;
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
    } else if (code === "report_deleted") {
      if (request === detailRequest) {
        saveError.value = "该反馈已删除，请恢复后再更新状态。";
        await loadDetail();
      }
      await load();
    } else if (code === "forbidden") {
      adminRole.value = "";
      if (request === detailRequest) ElMessage.error("当前账号没有更新反馈状态的权限。");
    } else if (request === detailRequest) {
      saveError.value = "状态保存失败，请重试。";
    }
  } finally {
    saving.value = false;
  }
}

function operationError(error: unknown, fallback: string) {
  const code = error instanceof Error ? error.message : "";
  const messages: Record<string, string> = {
    forbidden: "当前账号没有执行该操作的权限。",
    report_deleted: "该反馈已删除，请先恢复后再更新状态。",
    soft_delete_required: "请先删除该反馈，再执行永久删除。",
    image_delete_failed: "截图删除失败，反馈记录仍保留，可稍后重试。",
    delete_in_progress: "该反馈正在永久删除，请稍后重试。",
    delete_conflict: "反馈状态已变化，请刷新后重试。",
    invalid_image: "反馈截图地址异常，未执行永久删除。",
    not_found: "反馈不存在或已被永久删除，请刷新列表。",
  };
  return messages[code] || fallback;
}

async function refreshDetail(id: string) {
  if (detailOpen.value && detailId.value === id) await loadDetail();
}

async function softDelete(report: BugReport) {
  if (actingId.value) return;
  try {
    await ElMessageBox.confirm(
      "删除后这条反馈会从客户端隐藏，可在「已删除」中恢复。确认删除？",
      "删除反馈",
      { type: "warning", confirmButtonText: "确认删除", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  actingId.value = report.id;
  try {
    const result = await adminPost<{ ok: boolean; item: BugReport }>("bug-report-soft-delete", { id: report.id });
    if (!result.ok) throw new Error("delete_failed");
    ElMessage.success("反馈已删除，可在「已删除」中恢复");
    await Promise.all([load(), refreshDetail(report.id)]);
  } catch (error) {
    ElMessage.error(operationError(error, "删除反馈失败，请重试。"));
  } finally {
    actingId.value = "";
  }
}

async function restore(report: BugReport) {
  if (actingId.value) return;
  try {
    await ElMessageBox.confirm(
      "恢复后这条反馈会重新显示给客户端。确认恢复？",
      "恢复反馈",
      { type: "warning", confirmButtonText: "确认恢复", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  actingId.value = report.id;
  try {
    const result = await adminPost<{ ok: boolean; item: BugReport }>("bug-report-restore", { id: report.id });
    if (!result.ok) throw new Error("restore_failed");
    ElMessage.success("反馈已恢复");
    await Promise.all([load(), refreshDetail(report.id)]);
  } catch (error) {
    ElMessage.error(operationError(error, "恢复反馈失败，请重试。"));
  } finally {
    actingId.value = "";
  }
}

async function permanentDelete(report: BugReport) {
  if (actingId.value) return;
  const imageText = report.images.length ? `和 ${report.images.length} 张截图` : "";
  try {
    await ElMessageBox.confirm(
      `将永久删除这条反馈${imageText}，删除后无法恢复。确认继续？`,
      "永久删除反馈",
      {
        type: "error",
        confirmButtonText: "永久删除",
        cancelButtonText: "取消",
        confirmButtonClass: "el-button--danger",
      },
    );
  } catch {
    return;
  }
  actingId.value = report.id;
  try {
    const result = await adminPost<{ ok: boolean; deleted: boolean }>("bug-report-permanent-delete", { id: report.id });
    if (!result.ok || !result.deleted) throw new Error("delete_failed");
    if (detailOpen.value && detailId.value === report.id) detailOpen.value = false;
    ElMessage.success("反馈已永久删除");
    await load();
  } catch (error) {
    ElMessage.error(operationError(error, "永久删除失败，请重试。"));
    await load();
    await refreshDetail(report.id);
  } finally {
    actingId.value = "";
  }
}

function refresh() {
  void load();
  void adminPost<AdminMe>("admin-me")
    .then(({ role }) => { adminRole.value = role; })
    .catch(() => {
      adminRole.value = "";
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
.row-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 0 4px; }
.deleted-tip { margin-top: 12px; }
.pager { display: flex; justify-content: safe flex-end; margin-top: 16px; overflow-x: auto; }
.detail-content { min-height: 80px; }
.report-title { margin: 0 0 14px; overflow-wrap: anywhere; }
.detail-heading { margin: 16px 0 8px; font-size: 14px; }
.report-body { margin: 0; padding: 12px; background: var(--el-fill-color-light); border-radius: 6px; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
.image-links { display: flex; flex-wrap: wrap; gap: 8px 16px; margin: 0; padding: 0; list-style: none; }
.image-links a { color: var(--el-color-primary); text-decoration: underline; }
.reply-list { display: flex; flex-direction: column; gap: 10px; margin-bottom: 12px; }
.reply-item { padding: 10px 12px; border-radius: 8px; background: var(--el-fill-color-light); }
.reply-meta { margin-bottom: 4px; color: var(--el-text-color-secondary); font-size: 12px; }
.reply-body { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
.reply-form { margin-top: 8px; }
</style>
