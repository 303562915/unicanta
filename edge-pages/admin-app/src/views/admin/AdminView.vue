<template>
  <div class="admin-page">
    <header class="admin-page__head">
      <div>
        <h2>{{ title }}</h2>
        <p>{{ subtitle }}</p>
      </div>
      <el-button
        v-if="mode !== 'users' && mode !== 'content' && mode !== 'sponsors'"
        round
        :icon="Refresh"
        @click="load"
      >
        刷新
      </el-button>
    </header>

    <template v-if="mode === 'overview'">
      <div class="admin-stat-grid">
        <el-card v-for="card in statCards" :key="card.key" class="admin-stat-card" shadow="never">
          <span>{{ card.label }}</span>
          <strong>{{ stats?.tables?.[card.key] ?? '—' }}</strong>
          <small>{{ card.source }}</small>
        </el-card>
      </div>
      <el-card shadow="never" class="admin-card">
        <template #header>
          <div class="admin-card__title">
            <span>数据概览</span>
            <span class="koi-muted">{{ statsMeta }}</span>
          </div>
        </template>
        <el-table :data="statRows" stripe>
          <el-table-column prop="name" label="数据表" />
          <el-table-column prop="value" label="行数">
            <template #default="scope">{{ scope.row.value ?? '不可用' }}</template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <template v-else-if="mode === 'users'">
      <el-card shadow="never" class="admin-card">
        <div class="admin-toolbar">
          <el-input
            v-model="search"
            clearable
            placeholder="搜索名字 / 用户 ID"
            style="width: 280px"
            @keyup.enter="load"
          />
          <el-button type="primary" :icon="Search" @click="load">搜索用户</el-button>
        </div>
        <el-table v-loading="loading" :data="users" stripe @row-click="showUser">
          <el-table-column prop="id" label="ID" width="120" />
          <el-table-column prop="name" label="名称" min-width="180" />
          <el-table-column label="设备" min-width="180">
            <template #default="scope">{{ scope.row.model || '未上报机型' }} {{ scope.row.codename || '' }}</template>
          </el-table-column>
          <el-table-column prop="ip_region" label="地区" width="130" />
          <el-table-column label="状态" width="100">
            <template #default="scope">
              <el-tag :type="scope.row.banned ? 'danger' : 'success'" effect="light">
                {{ scope.row.banned ? '已封' : '正常' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="上次在线" min-width="180">
            <template #default="scope">{{ formatTime(scope.row.last_seen_at) }}</template>
          </el-table-column>
        </el-table>
      </el-card>
      <el-drawer v-model="detailVisible" title="用户详情" size="420px">
        <template v-if="detail">
          <el-descriptions :column="1" border>
            <el-descriptions-item label="用户">#{{ detail.id }} {{ detail.name }}</el-descriptions-item>
            <el-descriptions-item label="设备">{{ detail.model }} {{ detail.codename }} {{ detail.rom }}</el-descriptions-item>
            <el-descriptions-item label="地区">{{ detail.ip_region || '未知' }}</el-descriptions-item>
            <el-descriptions-item label="注册">{{ formatTime(detail.created_at) }}</el-descriptions-item>
            <el-descriptions-item label="设备键摘要">{{ (detail.device_keys || []).join('、') || '无' }}</el-descriptions-item>
            <el-descriptions-item label="凭据摘要">
              {{ (detail.credentials || []).map((c: { kind: string; fingerprint_short: string }) => `${c.kind} · ${c.fingerprint_short}…`).join('、') || '无' }}
            </el-descriptions-item>
          </el-descriptions>
          <el-divider />
          <el-button type="danger" @click="banSelected">封禁用户</el-button>
        </template>
      </el-drawer>
    </template>

    <template v-else-if="mode === 'bans'">
      <el-card shadow="never" class="admin-card">
        <template #header>
          <div class="admin-card__title">
            <span>封禁名单</span>
            <el-button size="small" :icon="Refresh" @click="load">刷新名单</el-button>
          </div>
        </template>
        <el-table v-loading="loading" :data="bans" stripe>
          <el-table-column label="对象" min-width="180">
            <template #default="scope">
              {{ scope.row.name || '未记录姓名' }} <span class="koi-muted">#{{ scope.row.user_id || '未知' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="130">
            <template #default="scope">
              <el-tag type="danger" effect="light">
                {{ scope.row.kind === 'user' ? '用户封禁' : scope.row.kind === 'device' ? '设备指纹' : 'Token 指纹' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="220" />
          <el-table-column label="时间" width="180">
            <template #default="scope">{{ formatTime(scope.row.created_at) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100">
            <template #default="scope">
              <el-button link type="primary" @click="unban(scope.row)">解封</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <template v-else-if="mode === 'content'">
      <el-card shadow="never" class="admin-card">
        <div class="admin-toolbar">
          <el-select v-model="domain" style="width: 180px" @change="load">
            <el-option v-for="item in domains" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-input
            v-model="search"
            clearable
            placeholder="搜索正文 / 作者 / ID"
            style="width: 280px"
            @keyup.enter="load"
          />
          <el-button type="primary" :icon="Search" @click="load">搜索内容</el-button>
        </div>
        <el-table v-loading="loading" :data="content" stripe>
          <el-table-column prop="id" label="ID" width="120" />
          <el-table-column label="内容" min-width="360">
            <template #default="scope">
              <strong>{{ scope.row.title }}</strong>
              <div class="koi-content-body">{{ scope.row.body }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="author" label="作者" width="140" />
          <el-table-column label="状态" width="100">
            <template #default="scope">
              <el-tag :type="scope.row.hidden ? 'danger' : 'success'" effect="light">
                {{ scope.row.hidden ? '已隐藏' : '正常' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="110">
            <template #default="scope">
              <el-tag v-if="domain === 'groups'" type="info">只读</el-tag>
              <el-button v-else :type="scope.row.hidden ? 'primary' : 'danger'" link @click="moderate(scope.row)">
                {{ scope.row.hidden ? '恢复' : '隐藏' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <template v-else-if="mode === 'airport-reviews'">
      <el-card shadow="never" class="admin-card">
        <div class="admin-toolbar">
          <el-select
            v-model="airportFilter"
            clearable
            filterable
            placeholder="全部机场"
            style="width: 300px"
            @change="load"
          >
            <el-option label="全部机场" value="" />
            <el-option
              v-for="item in airportOptions"
              :key="item.id"
              :label="`${item.name || '机场 #' + item.id} (${item.id}) · ${item.comment_count} 条`"
              :value="item.id"
            />
          </el-select>
          <el-input
            v-model="search"
            clearable
            placeholder="搜索评论正文 / 作者 / 机场 ID"
            style="width: 280px"
            @keyup.enter="load"
          />
          <el-button type="primary" :icon="Search" @click="load">搜索机场评价</el-button>
        </div>
        <el-table v-loading="loading" :data="airportComments" stripe>
          <el-table-column prop="id" label="评论 ID" width="180" />
          <el-table-column label="所属机场" min-width="200">
            <template #default="scope">
              <strong>{{ scope.row.airport_name || '机场 #' + scope.row.airport_id }}</strong>
              <span class="koi-muted"> #{{ scope.row.airport_id }}</span>
            </template>
          </el-table-column>
          <el-table-column label="评价内容" min-width="360">
            <template #default="scope">
              <div class="koi-content-body">{{ scope.row.body }}</div>
            </template>
          </el-table-column>
          <el-table-column label="作者" min-width="160">
            <template #default="scope">
              {{ scope.row.author || '未知' }}
              <span class="koi-muted" v-if="scope.row.author_id"> #{{ scope.row.author_id }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="130">
            <template #default="scope">
              <el-tag :type="scope.row.author_only ? 'warning' : scope.row.hidden ? 'danger' : 'success'" effect="light">
                {{ scope.row.author_only ? '仅作者可见' : scope.row.hidden ? '已隐藏' : '正常显示' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150">
            <template #default="scope">
              <el-button
                :type="scope.row.author_only ? 'primary' : 'warning'"
                link
                @click="toggleAirportComment(scope.row)"
              >
                {{ scope.row.author_only ? '恢复公开' : '仅作者可见' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>

    <template v-else>
      <el-card shadow="never" class="admin-card">
        <template #header>
          <div class="admin-card__title">
            <span>赞助审核</span>
            <el-select v-model="sponsorStatus" style="width: 130px" @change="load">
              <el-option label="待核对" value="pending" />
              <el-option label="已通过" value="approved" />
              <el-option label="已驳回" value="rejected" />
              <el-option label="全部" value="all" />
            </el-select>
          </div>
        </template>
        <el-table v-loading="loading" :data="sponsors" stripe>
          <el-table-column prop="id" label="ID" width="100" />
          <el-table-column label="申报人" min-width="180">
            <template #default="scope">
              #{{ scope.row.owner }} {{ scope.row.name }}
              <el-tag v-if="scope.row.anonymous" size="small">匿名</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="140">
            <template #default="scope">
              ¥{{ scope.row.claimed_amount }}
              <span v-if="scope.row.confirmed_amount != null"> / ¥{{ scope.row.confirmed_amount }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110">
            <template #default="scope">
              <el-tag :type="scope.row.status === 'pending' ? 'warning' : scope.row.status === 'approved' ? 'success' : 'danger'" effect="light">
                {{ statusText(scope.row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="220">
            <template #default="scope">
              <template v-if="scope.row.status === 'pending'">
                <el-button type="success" link @click="reviewSponsor(scope.row, 'approve')">核对通过</el-button>
                <el-button type="danger" link @click="reviewSponsor(scope.row, 'reject')">驳回</el-button>
              </template>
              <span v-else class="koi-muted">{{ formatTime(scope.row.reviewed_at || scope.row.created_at) }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminApi, type AirportComment, type AirportReviewAirport, type ContentItem, type SponsorClaim, type Stats, type User } from "../../api/admin";
const props = defineProps<{ mode: "overview" | "users" | "bans" | "content" | "airport-reviews" | "sponsors" }>();
const titleMap = { overview: "运营概览", users: "用户管理", bans: "封禁管理", content: "内容审核", "airport-reviews": "机场评价管理", sponsors: "赞助审核" };
const subtitleMap = { overview: "实时查看边缘数据与审核队列", users: "搜索身份、设备摘要与最近在线状态", bans: "管理用户封禁与指纹封禁", content: "统一处理社区内容", "airport-reviews": "审核机场评价，可将极端评论设为仅作者本人可见", sponsors: "核对申报并维护赞助榜" };
const title = computed(() => titleMap[props.mode]); const subtitle = computed(() => subtitleMap[props.mode]);
const loading = ref(false); const search = ref(""); const stats = ref<Stats>(); const users = ref<User[]>([]); const detail = ref<any>(); const detailVisible = ref(false); const bans = ref<any[]>([]); const content = ref<ContentItem[]>([]); const airportComments = ref<AirportComment[]>([]); const airportOptions = ref<AirportReviewAirport[]>([]); const airportFilter = ref(""); const sponsors = ref<SponsorClaim[]>([]); const domain = ref("comments"); const sponsorStatus = ref("pending");
const statCards = [{ key: "users", label: "用户总数", source: "identity_principal" }, { key: "bans", label: "封禁用户", source: "identity_ban" }, { key: "comments_local", label: "本地评论", source: "comments" }, { key: "update_reports", label: "更新报告", source: "update_reports" }];
const domains = [{ value: "comments", label: "评论" }, { value: "posts", label: "帖子" }, { value: "post_comments", label: "帖子回帖" }, { value: "plans", label: "方案" }, { value: "shared_plan_comments", label: "分享方案评论" }, { value: "groups", label: "群聊" }, { value: "messages", label: "聊天消息" }];
const statRows = computed(() => Object.entries(stats.value?.tables || {}).map(([name, value]) => ({ name, value })));
const statsMeta = computed(() => stats.value ? `统计上限每表 ${stats.value.cap} 行 · ${formatTime(stats.value.generated_at)}` : "正在读取 D1 表统计");
const formatTime = (value?: string) => value ? new Date(value).toLocaleString("zh-CN", { hour12: false }) : "";
const statusText = (status: string) => ({ pending: "待核对", approved: "已通过", rejected: "已驳回" }[status] || status);
async function run(action: () => Promise<void>) { loading.value = true; try { await action(); } catch (e) { ElMessage.error(e instanceof Error ? e.message : "请求失败"); } finally { loading.value = false; } }
async function load() { await run(async () => { if (props.mode === "overview") stats.value = await adminApi.stats(); else if (props.mode === "users") users.value = await adminApi.users(search.value); else if (props.mode === "bans") bans.value = await adminApi.bans(); else if (props.mode === "content") content.value = await adminApi.content(domain.value, search.value); else if (props.mode === "airport-reviews") { airportOptions.value = await adminApi.airportReviewAirports(); airportComments.value = await adminApi.airportComments(search.value, airportFilter.value); } else sponsors.value = await adminApi.sponsors(sponsorStatus.value); }); }
async function showUser(row: User) { await run(async () => { detail.value = await adminApi.userDetail(String(row.id)); detailVisible.value = true; }); }
async function banSelected() { if (!detail.value) return; const reason = await ElMessageBox.prompt("封禁原因（可空）", "封禁用户", { inputValue: "" }).catch(() => null); if (!reason) return; await run(async () => { await adminApi.ban(String(detail.value.id), String(reason.value || "")); ElMessage.success("已封禁"); detailVisible.value = false; await load(); }); }
async function unban(row: any) { await ElMessageBox.confirm("确认解封这一条？", "解封", { type: "warning" }); await run(async () => { await adminApi.unban(String(row.id)); ElMessage.success("已解封"); await load(); }); }
async function moderate(row: ContentItem) { await ElMessageBox.confirm(`${row.hidden ? "恢复" : "隐藏"}这条内容？`, "内容审核", { type: "warning" }); await run(async () => { await adminApi.moderate(domain.value, String(row.id), !Boolean(row.hidden)); ElMessage.success("已更新"); await load(); }); }
async function toggleAirportComment(row: AirportComment) { const next = !Boolean(row.author_only); await ElMessageBox.confirm(next ? "设为仅作者本人可见？其他用户将看不到这条评价。" : "恢复这条评价为所有人可见？", "机场评价审核", { type: "warning" }); await run(async () => { await adminApi.setAirportCommentVisibility(String(row.id), next); ElMessage.success(next ? "已设为仅作者可见" : "已恢复公开"); await load(); }); }
async function reviewSponsor(row: SponsorClaim, action: "approve" | "reject") { if (action === "reject") { await ElMessageBox.confirm("确认驳回这条赞助申报？", "赞助审核", { type: "warning" }); await run(async () => { await adminApi.reviewSponsor({ id: row.id, action }); ElMessage.success("已驳回"); await load(); }); return; } const amount = await ElMessageBox.prompt("确认到账金额", "通过赞助申报", { inputValue: String(row.claimed_amount || "") }).catch(() => null); if (!amount) return; await run(async () => { await adminApi.reviewSponsor({ id: row.id, action, confirmed_amount: Number(amount.value), payment_time: new Date().toISOString() }); ElMessage.success("已通过"); await load(); }); }
function refreshHandler() { load(); }
onMounted(() => { window.addEventListener("koi-admin-refresh", refreshHandler); load(); }); onUnmounted(() => window.removeEventListener("koi-admin-refresh", refreshHandler));
</script>

<style lang="scss" scoped>
.admin-page {
  min-height: 100%;
  padding: 18px 20px 30px;
}

.admin-page__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin: 0 2px 16px;
}

.admin-page__head h2 {
  margin: 0;
  color: var(--el-text-color-primary);
  font-size: var(--koi-font-display, 18px);
  font-weight: 600;
  line-height: 1.4;
  letter-spacing: 0.01em;
}

.admin-page__head p {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: var(--koi-font-caption, 12px);
  line-height: 1.6;
}

.admin-stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.admin-stat-card {
  border: 1px solid var(--koi-card-border, var(--el-border-color-light));
  border-radius: var(--koi-card-radius, 8px);
}

.admin-stat-card :deep(.el-card__body) {
  display: flex;
  min-height: 112px;
  flex-direction: column;
  justify-content: center;
  padding: 18px 20px;
}

.admin-stat-card span,
.admin-stat-card small {
  color: var(--el-text-color-secondary);
  font-size: var(--koi-font-caption, 12px);
}

.admin-stat-card strong {
  margin: 8px 0 4px;
  color: var(--el-color-primary);
  font-size: 28px;
  font-weight: 600;
  line-height: 1.1;
}

.admin-card {
  margin-bottom: 16px;
  border: 1px solid var(--koi-card-border, var(--el-border-color-light));
  border-radius: var(--koi-card-radius, 8px);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
}

.admin-card :deep(.el-card__header) {
  padding: 14px 20px;
  border-bottom-color: var(--el-border-color-lighter);
}

.admin-card :deep(.el-card__body) {
  padding: 18px 20px;
}

.admin-card__title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  font-weight: 600;
}

.admin-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
}

.admin-toolbar :deep(.el-input),
.admin-toolbar :deep(.el-select) {
  margin: 0;
}

.koi-content-body {
  max-width: 760px;
  margin-top: 4px;
  color: var(--el-text-color-regular);
  font-size: var(--koi-font-body, 14px);
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

:deep(.el-table th.el-table__cell) {
  background: var(--el-fill-color-lighter);
}

:deep(.el-table .cell) {
  line-height: 1.55;
}

@media (max-width: 900px) {
  .admin-stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .admin-page {
    padding: 14px 12px 24px;
  }

  .admin-page__head {
    align-items: stretch;
    flex-direction: column;
  }

  .admin-stat-grid {
    grid-template-columns: 1fr;
  }

  .admin-toolbar :deep(.el-input),
  .admin-toolbar :deep(.el-select) {
    width: 100% !important;
  }
}
</style>
