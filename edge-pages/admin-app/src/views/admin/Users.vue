<template>
  <section class="users-page">
    <header class="page-head">
      <div><h2>用户与身份档案</h2><p>搜索用户、查看身份聚合详情，直接跳转到该用户的全部评论、帖子或机场评价</p></div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon closable @close="error = ''" />
    <el-card shadow="never" class="work-card">
      <div class="toolbar">
        <el-input v-model="search" clearable placeholder="用户 ID / 昵称" style="width: 230px" @keyup.enter="searchNow" @clear="searchNow" />
        <el-select v-model="status" clearable placeholder="封禁状态" style="width: 140px" @change="searchNow">
          <el-option label="正常" value="active" /><el-option label="已封禁" value="banned" />
        </el-select>
        <el-select v-model="hasFix" clearable placeholder="修正提交" style="width: 150px" @change="searchNow">
          <el-option label="有修正提交" value="true" /><el-option label="无修正提交" value="false" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="searchNow">查询</el-button>
        <span class="total">共 {{ total }} 条</span>
      </div>
      <el-table v-loading="loading" :data="rows" stripe border class="responsive-table">
        <el-table-column prop="id" label="用户 ID" width="120" />
        <el-table-column prop="name" label="昵称" min-width="140" />
        <el-table-column prop="model" label="机型" min-width="130" />
        <el-table-column prop="codename" label="代号" min-width="110" />
        <el-table-column prop="rom" label="系统" min-width="110" />
        <el-table-column prop="ip_region" label="地区" min-width="100" />
        <el-table-column label="最近活跃" min-width="170"><template #default="{ row }">{{ time(row.last_seen_at) }}</template></el-table-column>
        <el-table-column label="状态" width="90"><template #default="{ row }"><el-tag :type="row.banned ? 'danger' : 'success'">{{ row.banned ? '已封禁' : '正常' }}</el-tag></template></el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">查看</el-button>
            <el-button link type="primary" @click="goComments(row)">评论</el-button>
            <el-button link type="primary" @click="goContent(row, 'posts')">帖子</el-button>
            <el-button v-if="!row.banned" link type="warning" @click="toggleBan(row)">封禁</el-button>
            <el-button v-else link type="success" @click="toggleBan(row)">解封</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败' : '暂无用户'" /></template>
      </el-table>
      <div class="pager" v-if="total > 0">
        <el-pagination background layout="total, sizes, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" :page-sizes="[10, 20, 50, 100]" @size-change="changeLimit" @current-change="changePage" />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="用户详情" size="min(780px, 94vw)">
      <el-alert v-if="detailError" :title="detailError" type="error" show-icon />
      <div v-if="detail" class="detail-body">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="用户 ID">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="昵称">{{ detail.name || '—' }}</el-descriptions-item>
          <el-descriptions-item label="状态"><el-tag :type="detail.banned ? 'danger' : 'success'">{{ detail.banned ? '已封禁' : '正常' }}</el-tag></el-descriptions-item>
          <el-descriptions-item label="机型">{{ detail.market_name || detail.model || '—' }} {{ detail.codename ? `(${detail.codename})` : '' }}</el-descriptions-item>
          <el-descriptions-item label="系统">{{ [detail.rom, detail.rom_version, detail.rom_build].filter(Boolean).join(' ') || '—' }}</el-descriptions-item>
          <el-descriptions-item label="地区">{{ detail.ip_region || '—' }}</el-descriptions-item>
          <el-descriptions-item label="注册时间">{{ time(detail.created_at) }}</el-descriptions-item>
          <el-descriptions-item label="最近活跃">{{ time(detail.last_seen_at) }}</el-descriptions-item>
          <el-descriptions-item label="简介" :span="2">{{ detail.bio || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-actions">
          <el-button type="primary" @click="goComments(detail)">查看全部评论</el-button>
          <el-button @click="goContent(detail, 'posts')">查看帖子</el-button>
          <el-button @click="goAirportReviews(detail)">查看机场评价</el-button>
          <el-button @click="goBans(detail)">查看封禁记录</el-button>
          <el-button v-if="!detail.banned" type="warning" @click="toggleBan(detail)">封禁用户</el-button>
          <el-button v-else type="success" @click="toggleBan(detail)">解封用户</el-button>
        </div>

        <h3 class="section-title">内容贡献</h3>
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item v-for="(count, key) in detail.contributions || {}" :key="key" :label="contributionLabel(String(key))">{{ count ?? '—' }}</el-descriptions-item>
        </el-descriptions>

        <h3 class="section-title">勋章 / 称号授予</h3>
        <div class="title-block">
          <div class="title-line">
            <span class="title-label">当前生效称号</span>
            <div class="title-tags">
              <el-tag
                v-for="title in detail.current_titles || []"
                :key="title.key"
                :type="titleTagType(title.variant)"
                effect="light"
              >{{ title.label }}</el-tag>
              <span v-if="!(detail.current_titles?.length)" class="muted">暂无称号</span>
            </div>
          </div>
          <div class="title-line">
            <span class="title-label">手工授予</span>
            <div class="title-tags">
              <el-check-tag
                v-for="(label, key) in STANDARD_TITLE_GRANTS"
                :key="key"
                :checked="titleForm.grants.includes(key)"
                @change="toggleStandardTitle(key)"
              >{{ label }}</el-check-tag>
            </div>
          </div>
          <div class="title-custom-row">
            <el-input
              v-model="customTitle"
              maxlength="32"
              placeholder="输入自定义称号，如：社区之星"
              @keyup.enter="addCustomTitle"
            />
            <el-button @click="addCustomTitle">添加称号</el-button>
          </div>
          <div v-if="customGrants.length" class="title-tags custom-tags">
            <el-tag v-for="title in customGrants" :key="title" closable @close="removeTitleGrant(title)">{{ title }}</el-tag>
          </div>
          <div class="detail-actions">
            <el-button type="primary" :loading="titleSaving" @click="saveTitles">保存称号授予</el-button>
            <span class="muted">自动达到条件获得的称号只展示；手工授予可多选、添加或移除后保存。</span>
          </div>
        </div>

        <h3 class="section-title">凭据摘要</h3>
        <el-table v-if="detail.credentials?.items?.length" :data="detail.credentials.items" size="small" border>
          <el-table-column prop="kind" label="类型" width="110" />
          <el-table-column prop="fingerprint_short" label="短指纹" width="140" />
          <el-table-column label="创建时间" min-width="160"><template #default="{ row }">{{ time(row.created_at) }}</template></el-table-column>
          <el-table-column label="最近使用" min-width="160"><template #default="{ row }">{{ time(row.last_seen_at) }}</template></el-table-column>
        </el-table>
        <el-empty v-else description="暂无凭据摘要" :image-size="48" />

        <h3 class="section-title">封禁信息</h3>
        <el-table v-if="detail.bans?.fingerprints?.length" :data="detail.bans.fingerprints" size="small" border>
          <el-table-column prop="kind" label="类型" width="100" />
          <el-table-column prop="fingerprint_short" label="短指纹" width="140" />
          <el-table-column prop="reason" label="理由" min-width="160" />
          <el-table-column label="时间" min-width="160"><template #default="{ row }">{{ time(row.created_at) }}</template></el-table-column>
        </el-table>
        <div v-else class="muted">暂无指纹封禁；用户封禁状态：{{ detail.bans?.user ? '已封禁' : '未封禁' }}</div>

        <h3 class="section-title">内部备注</h3>
        <el-input v-model="noteForm.note" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="内部备注" />
        <el-input v-model="noteForm.tagsText" placeholder="标签，用逗号分隔" style="margin-top: 8px" />
        <el-button type="primary" style="margin-top: 8px" :loading="noteSaving" @click="saveNote">保存备注</el-button>

        <h3 class="section-title">最近管理事件</h3>
        <el-table v-if="detail.audit?.length" :data="detail.audit" size="small" border>
          <el-table-column label="时间" min-width="170"><template #default="{ row }">{{ time(row.created_at) }}</template></el-table-column>
          <el-table-column prop="action" label="动作" min-width="140" />
          <el-table-column prop="actor" label="操作者" min-width="140" />
          <el-table-column prop="result" label="结果" width="80" />
          <el-table-column prop="reason" label="理由" min-width="140" />
        </el-table>
        <el-empty v-else description="暂无管理事件" :image-size="48" />
      </div>
    </el-drawer>

    <el-dialog v-model="banDialog" title="封禁用户" width="min(520px, 94vw)" :close-on-click-modal="false">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="用户 ID">{{ banTarget?.id || '—' }}</el-descriptions-item>
        <el-descriptions-item label="昵称">{{ banTarget?.name || '未设置昵称' }}</el-descriptions-item>
      </el-descriptions>
      <el-form label-width="84px" class="ban-form">
        <el-form-item label="封禁理由">
          <el-select v-model="banPreset" style="width:100%">
            <el-option v-for="item in banReasons" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="banPreset === '其他（自定义）'" label="自定义理由">
          <el-input v-model="banCustomReason" maxlength="200" show-word-limit placeholder="填写封禁理由" />
        </el-form-item>
      </el-form>
      <el-alert title="将同时封禁用户身份、已登记设备与 Token 指纹。当前管理接口不支持设置到期天数。" type="info" :closable="false" />
      <template #footer><el-button @click="banDialog = false">取消</el-button><el-button type="danger" :loading="banSaving" @click="confirmBan">确认封禁</el-button></template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminPost } from "@/api/admin";

type UserRow = { id: string; name: string; model: string; codename: string; rom: string; ip_region: string; created_at: string; last_seen_at: string; banned: boolean; bio?: string; has_avatar?: boolean };
type Credential = { kind: string; fingerprint_short: string; created_at: string; last_seen_at: string };
type FingerprintBan = { kind: string; fingerprint_short: string; reason: string; created_at: string };
type AuditEvent = { id: string | number; action: string; domain: string; actor: string; role: string; result: string; reason: string; created_at: string };
type TitleView = { key: string; label: string; variant: string };
type UserDetail = UserRow & {
  rom_version?: number; rom_build?: string; market_name?: string;
  credentials?: { items?: Credential[]; counts?: Record<string, number> };
  bans?: { user?: boolean; fingerprints?: FingerprintBan[] };
  notes?: { note?: string; tags?: string[]; updated_at?: string } | null;
  title_grants?: string[];
  current_titles?: TitleView[];
  audit?: AuditEvent[];
  contributions?: Record<string, number | null>;
};

const router = useRouter();
const loading = ref(false); const error = ref("");
const search = ref(""); const status = ref(""); const hasFix = ref("");
const rows = ref<UserRow[]>([]); const total = ref(0); const offset = ref(0); const limit = ref(20);
const detailVisible = ref(false); const detailError = ref(""); const detail = ref<UserDetail | null>(null);
const noteSaving = ref(false); const noteForm = reactive({ note: "", tagsText: "" });
const titleSaving = ref(false); const titleForm = reactive({ grants: [] as string[] });
const customTitle = ref("");
const banDialog = ref(false), banSaving = ref(false), banTarget = ref<UserRow | UserDetail | null>(null);
const banPreset = ref("广告"), banCustomReason = ref("");
const banReasons = ["广告", "骚扰", "违规内容", "其他（自定义）"];
const STANDARD_TITLE_GRANTS: Record<string, string> = {
  staff: "维护者", sponsor: "赞助者", founder: "元老", author: "方案作者",
  reviewer_10: "评价者", reviewer_50: "评价家", reviewer_200: "首席评测",
};
const customGrants = computed(() => titleForm.grants.filter((item) => !Object.prototype.hasOwnProperty.call(STANDARD_TITLE_GRANTS, item)));
function titleGrantKey(value: string) {
  return Object.prototype.hasOwnProperty.call(STANDARD_TITLE_GRANTS, value)
    ? value
    : Object.keys(STANDARD_TITLE_GRANTS).find((key) => STANDARD_TITLE_GRANTS[key] === value) || value;
}
const TITLE_TAG_TYPES: Record<string, "warning" | "danger" | "success" | "info"> = {
  gold: "warning", red: "danger", green: "success", cyan: "info",
};
function titleTagType(variant: string) { return TITLE_TAG_TYPES[variant] || "info"; }
function toggleStandardTitle(key: string) {
  if (titleForm.grants.includes(key)) titleForm.grants = titleForm.grants.filter((item) => item !== key);
  else if (titleForm.grants.length >= 10) ElMessage.warning("最多授予 10 个手工称号");
  else titleForm.grants.push(key);
}
function addCustomTitle() {
  const value = titleGrantKey(customTitle.value.trim());
  if (!value) return;
  if (Array.from(value).length > 32) { ElMessage.warning("称号最多 32 个字符"); return; }
  if (titleForm.grants.includes(value)) { ElMessage.info("该称号已经添加"); return; }
  if (titleForm.grants.length >= 10) { ElMessage.warning("最多授予 10 个手工称号"); return; }
  titleForm.grants.push(value);
  customTitle.value = "";
}
function removeTitleGrant(value: string) {
  titleForm.grants = titleForm.grants.filter((item) => item !== value);
}

const CONTRIBUTION_LABELS: Record<string, string> = {
  comments: "评论", community_comments_shadow: "影子评论", community_posts: "帖子", posts_snapshot: "快照帖子",
  plans: "用户方案", plans_snapshot: "快照方案", shared_plans: "分享方案", recommend_suggestions: "推荐申请",
  description_fixes: "描述修正",
};
function contributionLabel(key: string) { return CONTRIBUTION_LABELS[key] || key; }
function time(value?: string) { return value ? new Date(value).toLocaleString("zh-CN", { hour12: false }) : "—"; }

async function load() {
  loading.value = true; error.value = "";
  try {
    const result = await adminPost<{ items: UserRow[]; total: number }>("users-v2", { q: search.value.trim(), banned: status.value || undefined, has_fix: hasFix.value || undefined, limit: limit.value, offset: offset.value });
    rows.value = result.items || []; total.value = Number(result.total || 0);
  } catch (reason) { error.value = reason instanceof Error ? reason.message : "读取失败"; rows.value = []; total.value = 0; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
function searchNow() { offset.value = 0; void load(); }
function changeLimit(size: number) { limit.value = size; offset.value = 0; void load(); }
function changePage(page: number) { offset.value = (page - 1) * limit.value; void load(); }

async function loadDetail(id: string) {
  detailError.value = "";
  try {
    detail.value = await adminPost<UserDetail>("user-detail-v2", { id });
    noteForm.note = detail.value.notes?.note || "";
    noteForm.tagsText = (detail.value.notes?.tags || []).join(", ");
    titleForm.grants = [...new Set((detail.value.title_grants || []).map(titleGrantKey))];
  } catch (reason) { detailError.value = reason instanceof Error ? reason.message : "详情读取失败"; detail.value = null; }
}
async function openDetail(row: UserRow) { detailVisible.value = true; detail.value = null; await loadDetail(row.id); }

function goContent(user: UserRow | UserDetail, domain: string) { void router.push({ path: "/content", query: { author_id: String(user.id), domain } }); }
function goComments(user: UserRow | UserDetail) { goContent(user, "comments"); }
function goAirportReviews(user: UserRow | UserDetail) { void router.push({ path: "/airport-reviews", query: { author_id: String(user.id) } }); }
function goBans(user: UserRow | UserDetail) { void router.push({ path: "/bans", query: { q: String(user.id) } }); }

async function toggleBan(row: UserRow | UserDetail) {
  if (!row.banned) {
    banTarget.value = row; banPreset.value = "广告"; banCustomReason.value = ""; banDialog.value = true; return;
  }
  try { await ElMessageBox.confirm(`确认解封用户 ${row.name || row.id}，并解除关联设备与 Token 指纹封禁？`, "解封用户", { type: "warning", confirmButtonText: "确认解封" }); } catch { return; }
  try {
    const result = await adminPost<{ ok: boolean }>("unban-v2", { id: `user:${row.id}`, kind: "user", include_fingerprints: true });
    if (result.ok !== true) throw new Error("服务端未确认");
    ElMessage.success("用户已解封"); await load();
    if (detailVisible.value && detail.value?.id === row.id) await loadDetail(row.id);
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "解封失败"); }
}
async function confirmBan() {
  const row = banTarget.value; if (!row) return;
  const reason = banPreset.value === "其他（自定义）" ? banCustomReason.value.trim() : banPreset.value;
  if (!reason) { ElMessage.warning("请填写封禁理由"); return; }
  banSaving.value = true;
  try {
    const result = await adminPost<{ ok: boolean }>("ban-v2", { user_id: row.id, kinds: ["user", "device", "token"], reason });
    if (result.ok !== true) throw new Error("服务端未确认");
    banDialog.value = false; ElMessage.success("用户已封禁"); await load();
    if (detailVisible.value && detail.value?.id === row.id) await loadDetail(row.id);
  } catch (reasonError) { ElMessage.error(reasonError instanceof Error ? reasonError.message : "封禁失败"); }
  finally { banSaving.value = false; }
}
async function saveTitles() {
  if (!detail.value) return;
  titleSaving.value = true;
  try {
    const grants = [...new Set(titleForm.grants.map((item) => titleGrantKey(item.trim())).filter(Boolean))];
    const result = await adminPost<{ ok: boolean }>("user-titles-save", { user_id: detail.value.id, title_grants: grants });
    if (result.ok !== true) throw new Error("服务端未确认");
    ElMessage.success("称号授予已保存");
    await loadDetail(detail.value.id);
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "称号保存失败"); }
  finally { titleSaving.value = false; }
}
async function saveNote() {
  if (!detail.value) return;
  const tags = noteForm.tagsText.split(/[,，]/).map((item) => item.trim()).filter(Boolean);
  noteSaving.value = true;
  try {
    const result = await adminPost<{ ok: boolean }>("user-note-save", { user_id: detail.value.id, note: noteForm.note, tags });
    if (result.ok !== true) throw new Error("服务端未确认");
    ElMessage.success("备注已保存"); await loadDetail(detail.value.id);
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "保存失败"); }
  finally { noteSaving.value = false; }
}
onMounted(() => void load());
</script>

<style scoped>
.users-page { padding: 14px 8px 20px; min-width: 0; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; padding: 0 6px 10px; }
.page-head h2 { margin: 0; font-size: 18px; color: var(--el-text-color-primary); }
.page-head p { margin: 5px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.work-card { margin-top: 6px; }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 12px; }
.total { margin-left: auto; color: var(--el-text-color-secondary); }
.responsive-table { width: 100%; overflow: auto; }
.pager { display: flex; justify-content: flex-end; overflow-x: auto; margin-top: 16px; }
.detail-body { padding: 0 4px 24px; }
.detail-actions { display: flex; flex-wrap: wrap; gap: 8px; margin: 14px 0 4px; }
.section-title { margin: 18px 0 8px; font-size: 14px; color: var(--el-text-color-primary); }
.title-block { padding: 12px; border: 1px solid var(--el-border-color-lighter); border-radius: 8px; }
.title-line { display: flex; align-items: flex-start; gap: 10px; margin-bottom: 10px; }
.title-label { flex: 0 0 96px; padding-top: 4px; color: var(--el-text-color-secondary); font-size: 13px; }
.title-tags { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; min-width: 0; }
.title-custom-row { display: flex; gap: 8px; }
.custom-tags { margin-top: 10px; }
.muted { color: var(--el-text-color-secondary); font-size: 13px; }
@media (max-width: 680px) { .toolbar > * { max-width: 100%; } .page-head { padding-left: 0; } }
</style>
