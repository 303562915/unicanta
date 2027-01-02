<template>
  <section class="ambassador-review">
    <header class="page-head">
      <div>
        <h2>推广大使审核</h2>
        <p>核对作品链接与数据证据后授予等级；驳回原因会展示给申报人。</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" :disabled="busy" @click="loadList()">刷新</el-button>
    </header>
    <el-card shadow="never">
      <el-form inline class="filters" @submit.prevent="searchNow">
        <el-form-item label="搜索">
          <el-input v-model="query" clearable placeholder="用户 ID / 昵称 / 作品链接" :disabled="busy" @clear="searchNow" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="statusFilter" :disabled="busy" @change="searchNow">
            <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item><el-button type="primary" :icon="Search" native-type="submit" :disabled="busy">查询</el-button></el-form-item>
      </el-form>
      <el-alert v-if="listError" :title="listError" type="error" show-icon :closable="false" class="feedback" />
      <el-table v-loading="loading" :data="rows" stripe border class="claims-table" :empty-text="listError ? '加载失败，请重试' : '暂无申报'">
        <el-table-column prop="id" label="申报 ID" width="100" />
        <el-table-column label="申报人" min-width="160">
          <template #default="{ row }"><div>{{ row.name || '未设置昵称' }}</div><small>用户 {{ row.owner }}</small></template>
        </el-table-column>
        <el-table-column label="平台" width="100"><template #default="{ row }">{{ platformLabel(row.platform) }}</template></el-table-column>
        <el-table-column label="申报等级" width="100"><template #default="{ row }">L{{ row.requested_level }}</template></el-table-column>
        <el-table-column label="授予等级" width="100"><template #default="{ row }">{{ row.reviewed_level ? `L${row.reviewed_level}` : '—' }}</template></el-table-column>
        <el-table-column label="数据" min-width="205">
          <template #default="{ row }">浏览 {{ formatNumber(row.views) }} · 收藏 {{ formatNumber(row.favorites) }} · 赞 {{ formatNumber(row.likes) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="statusTone(row.status)">{{ statusLabel(row.status) }}</el-tag></template></el-table-column>
        <el-table-column label="申报时间" min-width="165"><template #default="{ row }">{{ formatTime(row.created_at) }}</template></el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }"><el-button link type="primary" :disabled="busy || loading" @click="openDetail(row.id)">{{ row.status === 'pending' ? '核对并审核' : '查看详情' }}</el-button></template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination
          background layout="total, sizes, prev, pager, next" :total="total" :page-size="pageSize" :current-page="page"
          :page-sizes="[10, 20, 50, 100]" :disabled="busy" @size-change="changePageSize" @current-change="changePage"
        />
      </div>
    </el-card>
    <el-drawer
      v-model="detailOpen" :title="`推广大使申报 #${detailId}`" size="min(700px, 96vw)"
      :close-on-click-modal="!busy" :close-on-press-escape="!busy" :show-close="!busy" @closed="onDetailClosed"
    >
      <el-skeleton v-if="detailLoading" :rows="9" animated />
      <template v-else>
        <el-alert v-if="detailError" :title="detailError" type="error" :closable="false" show-icon class="feedback">
          <el-button link type="primary" :disabled="busy" @click="loadDetail()">重试读取详情</el-button>
        </el-alert>
        <template v-if="detail">
          <el-descriptions :column="1" border>
            <el-descriptions-item label="申报人">{{ detail.name || '未设置昵称' }}（用户 {{ detail.owner }}）</el-descriptions-item>
            <el-descriptions-item label="状态"><el-tag :type="statusTone(detail.status)">{{ statusLabel(detail.status) }}</el-tag></el-descriptions-item>
            <el-descriptions-item label="平台">{{ platformLabel(detail.platform) }}</el-descriptions-item>
            <el-descriptions-item label="申报等级">L{{ detail.requested_level }}</el-descriptions-item>
            <el-descriptions-item label="作品链接">
              <a v-if="postUrl" :href="postUrl" target="_blank" rel="noopener noreferrer" referrerpolicy="no-referrer" class="material-link">{{ detail.post_url }}</a>
              <span v-else>链接不可用</span>
            </el-descriptions-item>
            <el-descriptions-item label="数据证据">
              <a v-if="evidenceUrl" :href="evidenceUrl" target="_blank" rel="noopener noreferrer" referrerpolicy="no-referrer" class="material-link">打开证据：{{ detail.evidence_url }}</a>
              <span v-else>链接不可用</span>
            </el-descriptions-item>
            <el-descriptions-item label="浏览 / 播放">{{ formatNumber(detail.views) }}</el-descriptions-item>
            <el-descriptions-item label="收藏">{{ formatNumber(detail.favorites) }}</el-descriptions-item>
            <el-descriptions-item label="点赞">{{ formatNumber(detail.likes) }}</el-descriptions-item>
            <el-descriptions-item label="申报说明"><span class="multiline">{{ detail.note || '未填写' }}</span></el-descriptions-item>
            <el-descriptions-item label="申报时间">{{ formatTime(detail.created_at) }}</el-descriptions-item>
            <template v-if="detail.status !== 'pending'">
              <el-descriptions-item label="授予等级">{{ detail.reviewed_level ? `L${detail.reviewed_level}` : '—' }}</el-descriptions-item>
              <el-descriptions-item label="审核说明"><span class="multiline">{{ detail.review_note || '未填写' }}</span></el-descriptions-item>
              <el-descriptions-item label="审核人">{{ detail.reviewer || '—' }}</el-descriptions-item>
              <el-descriptions-item label="审核时间">{{ formatTime(detail.reviewed_at) }}</el-descriptions-item>
            </template>
          </el-descriptions>
          <el-alert v-if="saveError" :title="saveError" type="error" :closable="false" show-icon class="feedback review-feedback" />
          <el-form v-if="detail.status === 'pending'" label-position="top" class="review-form" @submit.prevent>
            <el-alert :title="`请先核实作品与证据；本份申报最高可授予 L${detail.requested_level}。`" type="info" :closable="false" show-icon />
            <el-form-item label="通过时授予等级" required>
              <el-select v-model="approvalLevel" :disabled="busy" placeholder="选择授予等级">
                <el-option v-for="level in availableLevels" :key="level" :label="`推广大使 L${level}`" :value="level" />
              </el-select>
            </el-form-item>
            <el-form-item label="审核说明（驳回时必填）">
              <el-input v-model="reviewNote" type="textarea" :rows="4" :maxlength="500" show-word-limit :disabled="busy" placeholder="请说明核对结果或需要补充的材料，最多 500 字" />
            </el-form-item>
            <div class="review-actions">
              <el-button type="success" :disabled="busy || !approvalLevel" :loading="reviewAction === 'approve'" @click="submitReview('approve')">通过并授予等级</el-button>
              <el-button type="danger" plain :disabled="busy" :loading="reviewAction === 'reject'" @click="submitReview('reject')">驳回申报</el-button>
            </div>
          </el-form>
        </template>
      </template>
      <template #footer><el-button :disabled="busy" @click="detailOpen = false">关闭</el-button></template>
    </el-drawer>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Refresh, Search } from '@element-plus/icons-vue';
import {
  adminPost, type PageResult, type PromotionAmbassadorClaim, type PromotionAmbassadorLevel,
  type PromotionAmbassadorReviewRequest, type PromotionAmbassadorReviewResult, type PromotionAmbassadorStatus,
} from '@/api/admin';

const emit = defineEmits<{ 'busy-change': [busy: boolean]; forbidden: [] }>();
const statusOptions: Array<{ label: string; value: PromotionAmbassadorStatus | 'all' }> = [
  { label: '待审核', value: 'pending' }, { label: '已通过', value: 'approved' },
  { label: '已驳回', value: 'rejected' }, { label: '全部', value: 'all' },
];
const platformLabels: Record<string, string> = { coolapk: '酷安', bilibili: '哔哩哔哩', douyin: '抖音', other: '其他平台' };
const numberFormat = new Intl.NumberFormat('zh-CN');
const timeFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'short' });
const rows = ref<PromotionAmbassadorClaim[]>([]);
const query = ref('');
const activeQuery = ref('');
const statusFilter = ref<PromotionAmbassadorStatus | 'all'>('pending');
const page = ref(1);
const pageSize = ref(20);
const total = ref(0);
const loading = ref(false);
const listError = ref('');
const detailOpen = ref(false);
const detailId = ref('');
const detail = ref<PromotionAmbassadorClaim | null>(null);
const detailLoading = ref(false);
const detailError = ref('');
const saveError = ref('');
const approvalLevel = ref<PromotionAmbassadorLevel>();
const reviewNote = ref('');
const reviewAction = ref<'approve' | 'reject' | ''>('');
const busy = computed(() => reviewAction.value !== '');
const availableLevels = computed(() => ([1, 2, 3] as PromotionAmbassadorLevel[]).filter((level) => level <= Number(detail.value?.requested_level ?? 0)));
const postUrl = computed(() => safeHttpUrl(detail.value?.post_url));
const evidenceUrl = computed(() => safeHttpUrl(detail.value?.evidence_url));
let listRequest = 0;
let detailRequest = 0;
let disposed = false;

watch(busy, (value) => emit('busy-change', value), { flush: 'sync' });
function platformLabel(value: string) { return platformLabels[value] || value; }
function statusLabel(value: string) { return statusOptions.find((option) => option.value === value)?.label || value; }
function statusTone(value: string): 'warning' | 'success' | 'danger' | 'info' {
  return value === 'pending' ? 'warning' : value === 'approved' ? 'success' : value === 'rejected' ? 'danger' : 'info';
}
function formatNumber(value: number) { return Number.isFinite(Number(value)) ? numberFormat.format(Number(value)) : '—'; }
function formatTime(value: string | null) {
  const timestamp = value ? Date.parse(value) : NaN;
  return Number.isFinite(timestamp) ? timeFormat.format(timestamp) : '—';
}
function safeHttpUrl(value?: string) {
  if (!value || value.length < 8 || value.length > 500 || !/^https?:\/\//i.test(value) || /[\u0000-\u0020\u007f]/.test(value)) return '';
  try {
    const url = new URL(value);
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : '';
  } catch { return ''; }
}
function errorCode(error: unknown) { return error instanceof Error ? error.message : ''; }
function errorMessage(error: unknown, fallback: string) {
  const code = errorCode(error);
  const messages: Record<string, string> = {
    forbidden: '当前账号没有推广大使审核权限。',
    invalid_id: '申报编号无效，请刷新列表。',
    invalid_action: '审核动作无效，请刷新页面后重试。',
    invalid_status: '筛选状态无效，请重新选择。',
    invalid_level: '授予等级必须在 L1 到本份申报等级之间。',
    invalid_note: '驳回原因不能为空，审核说明最多 500 字。',
    not_found: '该申报已不存在，请刷新列表。',
    already_reviewed: '该申报已被审核，已重新读取最新状态。',
    conflict: '审核状态已发生变化，已重新读取，请核对后再操作。',
    data_unavailable: '申报服务暂时不可用，请稍后重试。',
    invalid_response: '服务端返回的申报数据不完整，请刷新后重试。',
    unconfirmed: '服务端未确认审核结果，已重新读取申报状态。',
  };
  if (code === 'forbidden') emit('forbidden');
  return messages[code] || (code.startsWith('请求过于频繁') ? code : fallback);
}
async function loadList() {
  if (disposed) return;
  const request = ++listRequest;
  loading.value = true;
  listError.value = '';
  try {
    const result = await adminPost<PageResult<PromotionAmbassadorClaim>>('promotion-ambassador-claims', {
      q: activeQuery.value, status: statusFilter.value, limit: pageSize.value, offset: (page.value - 1) * pageSize.value,
    });
    if (disposed || request !== listRequest) return;
    if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 0) throw new Error('invalid_response');
    const lastPage = Math.max(1, Math.ceil(result.total / pageSize.value));
    if (page.value > lastPage) { page.value = lastPage; await loadList(); return; }
    rows.value = result.items;
    total.value = result.total;
  } catch (error) {
    if (disposed || request !== listRequest) return;
    rows.value = [];
    total.value = 0;
    listError.value = errorMessage(error, '申报列表读取失败，请重试。');
  } finally {
    if (!disposed && request === listRequest) loading.value = false;
  }
}
function searchNow() {
  if (busy.value) return;
  activeQuery.value = query.value.trim();
  page.value = 1;
  void loadList();
}
function changePage(value: number) { if (!busy.value) { page.value = value; void loadList(); } }
function changePageSize(value: number) { if (!busy.value) { pageSize.value = value; page.value = 1; void loadList(); } }
function openDetail(id: string) {
  if (busy.value) return;
  detailId.value = String(id);
  saveError.value = '';
  detailOpen.value = true;
  void loadDetail();
}
async function loadDetail(preserveInput = false) {
  if (disposed || !detailOpen.value) return;
  const id = detailId.value;
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = '';
  detail.value = null;
  if (!preserveInput) { approvalLevel.value = undefined; reviewNote.value = ''; }
  try {
    const result = await adminPost<PromotionAmbassadorClaim>('promotion-ambassador-claims', { id });
    if (disposed || request !== detailRequest || !detailOpen.value || id !== detailId.value) return;
    if (String(result.id) !== id || !['pending', 'approved', 'rejected'].includes(result.status) || ![1, 2, 3].includes(Number(result.requested_level))) throw new Error('invalid_response');
    detail.value = result;
    if (!preserveInput || !availableLevels.value.includes(approvalLevel.value as PromotionAmbassadorLevel)) approvalLevel.value = Number(result.requested_level) as PromotionAmbassadorLevel;
  } catch (error) {
    if (disposed || request !== detailRequest || !detailOpen.value) return;
    detailError.value = errorMessage(error, '申报详情读取失败，请重试。');
  } finally {
    if (!disposed && request === detailRequest) detailLoading.value = false;
  }
}
function onDetailClosed() {
  if (detailOpen.value) return;
  detailRequest++;
  detail.value = null;
  detailLoading.value = false;
  saveError.value = '';
}
async function submitReview(action: 'approve' | 'reject') {
  const current = detail.value;
  if (busy.value || detailLoading.value || !detailOpen.value || !current || current.status !== 'pending') return;
  const note = reviewNote.value.trim();
  const level = approvalLevel.value;
  if (note.length > 500 || (action === 'reject' && !note)) { ElMessage.warning('请填写驳回原因，审核说明最多 500 字。'); return; }
  if (action === 'approve' && (!level || !availableLevels.value.includes(level))) { ElMessage.warning('请选择有效的授予等级。'); return; }
  const request = detailRequest;
  const id = current.id;
  const applicant = `${current.name || '未设置昵称'}（用户 ${current.owner}）`;
  reviewAction.value = action;
  saveError.value = '';
  try {
    try {
      await ElMessageBox.confirm(
        action === 'approve'
          ? `确认通过 ${applicant} 的申报 #${id}，并授予「推广大使 L${level}」称号？`
          : `确认驳回 ${applicant} 的申报 #${id}？驳回原因将展示给申报人。`,
        action === 'approve' ? '确认授予等级' : '确认驳回',
        { type: 'warning', confirmButtonText: action === 'approve' ? `通过并授予 L${level}` : '驳回申报', cancelButtonText: '取消' },
      );
    } catch { return; }
    if (disposed || request !== detailRequest || !detailOpen.value || detailId.value !== id || detail.value?.status !== 'pending') return;
    const payload: PromotionAmbassadorReviewRequest = action === 'approve'
      ? { id, action, level: level as PromotionAmbassadorLevel, note }
      : { id, action, note };
    const result = await adminPost<PromotionAmbassadorReviewResult>('promotion-ambassador-review', payload);
    if (disposed) return;
    if (result.ok !== true || String(result.id) !== id || result.status !== (action === 'approve' ? 'approved' : 'rejected') || (action === 'approve' ? Number(result.level) !== level : result.level !== null)) throw new Error('unconfirmed');
    ElMessage.success(action === 'approve' ? `申报 #${id} 已通过，已授予推广大使 L${level}` : `申报 #${id} 已驳回`);
    await Promise.all([loadList(), loadDetail()]);
  } catch (error) {
    if (disposed) return;
    saveError.value = errorMessage(error, '审核结果尚未确认，已重新读取申报状态，请核对后重试。');
    if (errorCode(error) !== 'forbidden') await Promise.all([loadList(), loadDetail(true)]);
  } finally {
    reviewAction.value = '';
  }
}
onMounted(() => { void loadList(); });
onBeforeUnmount(() => { disposed = true; listRequest++; detailRequest++; emit('busy-change', false); });
</script>

<style scoped>
.ambassador-review { padding: 14px 8px 20px; min-width: 0; }
.page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 14px; padding: 0 6px 12px; }
.page-head h2 { margin: 0; font-size: 18px; }
.page-head p { margin: 5px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.filters { display: flex; flex-wrap: wrap; gap: 0 16px; }
.filters .el-form-item { margin-right: 0; }
.filters .el-input { width: 270px; }
.filters .el-select { width: 140px; }
.claims-table { width: 100%; }
.claims-table small { color: var(--el-text-color-secondary); }
.pager { display: flex; justify-content: flex-end; overflow-x: auto; margin-top: 16px; }
.feedback { margin-bottom: 14px; }
.review-feedback { margin-top: 16px; }
.material-link { color: var(--el-color-primary); overflow-wrap: anywhere; }
.multiline { white-space: pre-wrap; overflow-wrap: anywhere; }
.review-form { margin-top: 20px; }
.review-form > .el-alert { margin-bottom: 16px; }
.review-form .el-select { width: 100%; }
.review-actions { display: flex; flex-wrap: wrap; gap: 10px; }
.review-actions .el-button + .el-button { margin-left: 0; }
@media (max-width: 680px) {
  .page-head { padding-left: 0; }
  .filters .el-form-item, .filters .el-input { width: 100%; }
}
</style>
