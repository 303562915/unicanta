<template>
  <section class="comment-reports">
    <header class="page-head">
      <div>
        <h2>评论举报与判官</h2>
        <p>查看判官队列与投票明细；管理员可直接一键封禁、删除评论、删除举报单或撤销封禁，不受票数限制。</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon closable @close="error = ''" />
    <el-card shadow="never" class="work-card">
      <div class="toolbar">
        <el-radio-group v-model="status" @change="searchNow">
          <el-radio-button label="pending">待评审</el-radio-button>
          <el-radio-button label="banned">已处理</el-radio-button>
          <el-radio-button label="all">全部</el-radio-button>
        </el-radio-group>
        <el-input v-model="search" clearable placeholder="评论内容 / 作者 / ID" style="width: 260px" @keyup.enter="searchNow" @clear="searchNow" />
        <el-button type="primary" :icon="Search" @click="searchNow">查询</el-button>
        <span class="total">共 {{ total }} 条</span>
      </div>

      <el-table v-loading="loading" :data="rows" stripe border class="responsive-table" empty-text="暂无举报单">
        <el-table-column prop="id" label="举报单 ID" width="140" />
        <el-table-column label="状态" width="92">
          <template #default="{ row }">
            <el-tag :type="row.status === 'banned' ? 'success' : 'warning'">
              {{ row.status === 'banned' ? '已处理' : '待评审' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="评论作者" min-width="130">
          <template #default="{ row }">
            {{ row.comment_author || ('#' + row.comment_author_id) }}
            <span class="muted">#{{ row.comment_author_id }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="comment_body" label="评论内容" min-width="240" show-overflow-tooltip />
        <el-table-column label="对象" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ kindLabel(row.kind) }} · {{ row.target }}</template>
        </el-table-column>
        <el-table-column label="票数" width="130">
          <template #default="{ row }">
            <span class="agree">赞成 {{ row.agree_count }}</span> / 反对 {{ row.disagree_count }}
          </template>
        </el-table-column>
        <el-table-column prop="created_at" label="举报时间" min-width="170" show-overflow-tooltip />
        <el-table-column prop="resolved_at" label="处理时间" min-width="170" show-overflow-tooltip />
        <el-table-column label="操作" width="350" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status !== 'banned'"
              size="small"
              type="primary"
              :loading="actingId === row.id"
              @click="runAction('approve', row)"
            >一键处理</el-button>
            <el-button
              v-if="row.status === 'banned'"
              size="small"
              type="danger"
              :loading="actingId === row.id"
              @click="runAction('revoke', row)"
            >撤销并解封</el-button>
            <el-button size="small" link type="primary" :disabled="Boolean(actingId)" @click="runAction('delete_comment', row)">删除评论</el-button>
            <el-button size="small" link type="danger" :disabled="Boolean(actingId)" @click="runAction('delete_report', row)">仅删举报单</el-button>
            <el-button size="small" link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next"
          :total="total"
          :page-size="limit"
          :current-page="Math.floor(offset / limit) + 1"
          :page-sizes="[10, 20, 50, 100]"
          @size-change="changeLimit"
          @current-change="changePage"
        />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="举报详情" size="min(720px, 94vw)">
      <el-alert v-if="detailError" :title="detailError" type="error" show-icon />
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="举报单 ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="detail.status === 'banned' ? 'success' : 'warning'">
              {{ detail.status === 'banned' ? '已处理' : '待评审' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="评论作者">
            {{ detail.comment_author || ('#' + detail.comment_author_id) }} #{{ detail.comment_author_id }}
          </el-descriptions-item>
          <el-descriptions-item label="评论对象">{{ kindLabel(detail.kind) }} · {{ detail.target }}</el-descriptions-item>
          <el-descriptions-item label="票数">赞成 {{ detail.agree_count }} / 反对 {{ detail.disagree_count }}</el-descriptions-item>
          <el-descriptions-item label="举报人">{{ detail.reporter_name }} #{{ detail.reporter_id }}</el-descriptions-item>
          <el-descriptions-item label="举报时间">{{ detail.created_at }}</el-descriptions-item>
          <el-descriptions-item label="处理时间">{{ detail.resolved_at || '—' }}</el-descriptions-item>
          <el-descriptions-item v-if="detail.resolved_user_id" label="处理用户" :span="2">
            {{ detail.resolved_user_name || ('#' + detail.resolved_user_id) }} #{{ detail.resolved_user_id }}
          </el-descriptions-item>
        </el-descriptions>
        <h3 class="section-title">评论内容</h3>
        <pre class="comment-body">{{ detail.comment_body }}</pre>
        <h3 class="section-title">判官投票（{{ detail.votes?.length || 0 }}）</h3>
        <el-table v-if="detail.votes?.length" :data="detail.votes || []" size="small" border>
          <el-table-column label="判官" min-width="140">
            <template #default="{ row }">{{ row.voter_name || ('#' + row.voter_id) }} <span class="muted">#{{ row.voter_id }}</span></template>
          </el-table-column>
          <el-table-column label="投票" width="100">
            <template #default="{ row }">
              <el-tag :type="row.vote > 0 ? 'danger' : 'info'">{{ row.vote > 0 ? '赞成封禁' : '不赞成' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="created_at" label="时间" min-width="170" />
        </el-table>
        <el-empty v-else description="还没有判官投票" :image-size="60" />
      </template>
    </el-drawer>
  </section>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminPost } from "@/api/admin";

type Vote = { voter_id: string; voter_name: string; vote: number; created_at: string };
type ReportRow = {
  id: string;
  comment_id: string;
  comment_source: string;
  kind: string;
  target: string;
  comment_author: string;
  comment_author_id: string;
  comment_body: string;
  reporter_id: string;
  reporter_name: string;
  status: string;
  agree_count: number;
  disagree_count: number;
  created_at: string;
  resolved_at: string;
  resolved_user_id: string;
  resolved_user_name: string;
  votes?: Vote[];
};

type ReportAction = "approve" | "delete_comment" | "revoke" | "delete_report";
const ACTION_LABELS: Record<ReportAction, string> = {
  approve: "一键封禁并处理",
  delete_comment: "删除评论并清理举报",
  delete_report: "仅删除举报单（保留封禁）",
  revoke: "撤销封禁并删除举报单",
};

const status = ref("pending");
const search = ref("");
const rows = ref<ReportRow[]>([]);
const total = ref(0);
const offset = ref(0);
const limit = ref(20);
const loading = ref(false);
const error = ref("");
const actingId = ref("");
const detailVisible = ref(false);
const detailError = ref("");
const detail = ref<ReportRow | null>(null);

function kindLabel(kind: string) {
  if (kind === "app") return "应用";
  if (kind === "plan") return "方案";
  if (kind === "airport") return "机场";
  if (kind === "recommend") return "推荐";
  return "评论";
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    const result = await adminPost<{ items: ReportRow[]; total: number }>("comment-reports-v2", {
      status: status.value,
      q: search.value.trim(),
      limit: limit.value,
      offset: offset.value,
    });
    rows.value = result.items || [];
    total.value = Number(result.total || 0);
  } catch (reason) {
    error.value = reason instanceof Error ? reason.message : "读取失败";
    rows.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function searchNow() {
  offset.value = 0;
  void load();
}

function changeLimit(size: number) {
  limit.value = size;
  offset.value = 0;
  void load();
}

function changePage(page: number) {
  offset.value = (page - 1) * limit.value;
  void load();
}

async function runAction(action: ReportAction, row: ReportRow) {
  if (actingId.value) return;
  const label = ACTION_LABELS[action] || action;
  try {
    await ElMessageBox.confirm(`将对举报单 #${row.id} 执行「${label}」，确认继续？`, "确认管理操作", {
      type: "warning",
      confirmButtonText: "确认执行",
    });
  } catch {
    return;
  }
  actingId.value = row.id;
  try {
    const result = await adminPost<{ ok: boolean }>("comment-report-action", {
      id: row.id,
      action,
      reason: label,
    });
    if (!result?.ok) throw new Error("服务端未确认处理完成");
    ElMessage.success("已处理");
    await load();
  } catch (reason) {
    ElMessage.error(reason instanceof Error ? reason.message : "操作失败");
  } finally {
    actingId.value = "";
  }
}

async function openDetail(row: ReportRow) {
  detailVisible.value = true;
  detailError.value = "";
  detail.value = null;
  try {
    detail.value = await adminPost<ReportRow>("comment-report-detail", { id: row.id });
  } catch (reason) {
    detailError.value = reason instanceof Error ? reason.message : "详情读取失败";
  }
}

onMounted(() => { void load(); });
</script>

<style scoped>
.comment-reports { padding: 14px 8px 20px; min-width: 0; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; padding: 0 6px 10px; }
.page-head h2 { margin: 0; font-size: 18px; color: var(--el-text-color-primary); }
.page-head p { margin: 5px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.work-card { margin-top: 6px; }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 12px; }
.total { margin-left: auto; color: var(--el-text-color-secondary); }
.responsive-table { width: 100%; overflow: auto; }
.pager { display: flex; justify-content: flex-end; overflow-x: auto; margin-top: 16px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; margin-left: 4px; }
.agree { color: var(--el-color-danger); font-weight: 600; }
.section-title { margin: 16px 0 8px; font-size: 14px; color: var(--el-text-color-primary); }
.comment-body {
  margin: 0;
  padding: 12px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  color: var(--el-text-color-primary);
  font-family: inherit;
  line-height: 1.6;
}
@media (max-width: 680px) {
  .toolbar > * { max-width: 100%; }
  .page-head { padding-left: 0; }
}
</style>
