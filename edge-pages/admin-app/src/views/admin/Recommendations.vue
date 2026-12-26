<template>
  <div class="rec-page">
    <AdminWorkbench title="推荐目录与申请" subtitle="目录读写、申请队列及审核操作均调用管理 API" :views="suggestionViews" :actions="suggestionActions" />
    <el-card shadow="never" class="catalog">
      <template #header>
        <div class="line">
          <b>推荐目录</b>
          <div>
            <el-input v-model="q" placeholder="搜索目录" clearable style="width: 210px" @keyup.enter="loadCatalog" @clear="loadCatalog" />
            <el-select v-model="category" clearable placeholder="分类" style="width: 150px" @change="loadCatalog">
              <el-option v-for="v in categories" :key="v" :label="categoryLabel(v)" :value="v" />
            </el-select>
            <el-button :loading="loading" @click="loadCatalog">刷新目录</el-button>
            <el-button @click="loadHistory">历史版本</el-button>
            <el-button type="primary" @click="newEntry">新增条目</el-button>
          </div>
        </div>
      </template>
      <el-alert v-if="error" :title="error" type="error" show-icon />
      <el-table v-loading="loading" :data="filtered" stripe>
        <el-table-column prop="id" label="条目 ID" width="140" />
        <el-table-column prop="name" label="名称" min-width="150" />
        <el-table-column label="分类" width="120"><template #default="s">{{ categoryLabel(s.row.category) }}</template></el-table-column>
        <el-table-column prop="url" label="链接" min-width="220" show-overflow-tooltip />
        <el-table-column label="启用" width="90"><template #default="s"><el-tag :type="s.row.enabled ? 'success' : 'info'">{{ s.row.enabled ? '启用' : '停用' }}</el-tag></template></el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="s"><el-button link @click="edit(s.row)">编辑</el-button><el-button link type="danger" @click="remove(s.row)">删除</el-button></template>
        </el-table-column>
        <template #empty><el-empty description="目录为空" /></template>
      </el-table>
      <div class="save-line">
        <span class="meta">目录版本：{{ version ?? '—' }} · 更新时间：{{ time(updated) }}</span>
        <el-input v-model="note" placeholder="保存备注" style="max-width: 360px" />
        <el-button type="success" :loading="saving" @click="saveCatalog">保存目录</el-button>
      </div>
    </el-card>
    <el-dialog v-model="dialog" title="目录条目" width="min(700px,94vw)">
      <el-form label-width="110px">
        <el-form-item label="条目 ID" required><el-input v-model="entry.id" :disabled="editing >= 0" /></el-form-item>
        <el-form-item label="名称" required><el-input v-model="entry.name" /></el-form-item>
        <el-form-item label="分类"><el-select v-model="entry.category" style="width:100%"><el-option v-for="v in categories" :key="v" :label="categoryLabel(v)" :value="v" /></el-select></el-form-item>
        <el-form-item label="链接"><el-input v-model="entry.url" /></el-form-item>
        <el-form-item label="图标"><el-input v-model="entry.icon" /></el-form-item>
        <el-form-item label="简介"><el-input v-model="entry.summary" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="别名"><el-select v-model="entry.aliases" multiple filterable allow-create default-first-option :reserve-keyword="false" style="width:100%" placeholder="输入别名后按回车添加" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="entry.enabled" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialog = false">取消</el-button><el-button @click="applyEntry">仅应用</el-button><el-button type="primary" :loading="saving" @click="applyAndSave">保存到目录</el-button></template>
    </el-dialog>
    <el-drawer v-model="historyOpen" title="目录版本历史（客户端在线优先读取的权威配置）" size="min(760px, 94vw)">
      <el-table v-loading="historyLoading" :data="historyRows" stripe>
        <el-table-column prop="id" label="版本记录 ID" width="110" />
        <el-table-column prop="version" label="目录版本" width="100" />
        <el-table-column prop="apps_count" label="条目数" width="90" />
        <el-table-column prop="note" label="备注" min-width="180" show-overflow-tooltip />
        <el-table-column prop="actor" label="操作者" min-width="150" show-overflow-tooltip />
        <el-table-column label="时间" min-width="180"><template #default="s">{{ time(s.row.created_at) }}</template></el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="s"><el-button link type="warning" @click="rollback(s.row)">回滚</el-button></template>
        </el-table-column>
        <template #empty><el-empty description="暂无版本记录" /></template>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import { adminPost, type AdminRow, type AdminActionSpec, type AdminRowAction, type AdminViewSpec } from '@/api/admin';

const suggestionStatus = [
  { label: '待处理', value: 'pending' }, { label: '已通过', value: 'approved' }, { label: '已驳回', value: 'rejected' },
  { label: '已合并', value: 'merged' }, { label: '全部', value: 'all' },
];
const suggestionRowActions: AdminRowAction[] = [
  { label: '通过', action: 'recommend-suggestion-review', when: (row) => row.review_status !== 'approved', payload: (row) => ({ id: row.id, action: 'approve', reason: '后台审核通过' }), confirm: '确认通过这条推荐申请？' },
  { label: '驳回', action: 'recommend-suggestion-review', dangerous: true, when: (row) => row.review_status !== 'rejected', payload: (row) => ({ id: row.id, action: 'reject', reason: '后台审核驳回' }), confirm: '确认驳回这条推荐申请？' },
  { label: '重开', action: 'recommend-suggestion-review', dangerous: true, when: (row) => row.review_status !== 'pending', payload: (row) => ({ id: row.id, action: 'reopen', reason: '后台重开' }), confirm: '确认重开这条推荐申请？' },
];
const suggestionViews: AdminViewSpec[] = [
  { label: '推荐申请', action: 'recommend-suggestions', detailAction: 'recommend-suggestion-detail', statusOptions: suggestionStatus, rowActions: suggestionRowActions },
];
const suggestionActions: AdminActionSpec[] = [
  { label: '申请通过', action: 'recommend-suggestion-review', defaults: { id: '', action: 'approve', merged_into: '', reason: '' } },
  { label: '申请驳回', action: 'recommend-suggestion-review', defaults: { id: '', action: 'reject', reason: '' }, dangerous: true },
  { label: '合并到条目', action: 'recommend-suggestion-review', defaults: { id: '', action: 'merge', merged_into: '', reason: '' }, dangerous: true },
  { label: '重新打开', action: 'recommend-suggestion-review', defaults: { id: '', action: 'reopen', reason: '' }, dangerous: true },
];
const q = ref(''), category = ref('');
const categories = ['vpn', 'system', 'privacy', 'other'];
const categoryLabels: Record<string, string> = { vpn: '科学上网', system: '系统工具', privacy: '隐私安全', other: '其他' };
function categoryLabel(value: unknown) { const key = String(value || ''); return categoryLabels[key] || key || '其他'; }
function time(value: unknown) { return value ? new Date(String(value)).toLocaleString('zh-CN', { hour12: false }) : '—'; }
const loading = ref(false), saving = ref(false), error = ref('');
const note = ref(''), version = ref<number | undefined>(), updated = ref('');
const apps = ref<AdminRow[]>([]);
const dialog = ref(false), editing = ref(-1);
const historyOpen = ref(false), historyLoading = ref(false), historyRows = ref<AdminRow[]>([]);
const entry = reactive({ id: '', name: '', category: 'other', url: '', icon: '', summary: '', aliases: [] as string[], enabled: true });
const filtered = computed(() => apps.value.filter((x) => (!category.value || x.category === category.value) && (!q.value || JSON.stringify(x).toLowerCase().includes(q.value.toLowerCase()))));

async function loadCatalog() {
  loading.value = true; error.value = '';
  try {
    // 编辑/保存必须基于完整目录；搜索和分类只在本地过滤展示，避免把筛选后的子集写回覆盖全量。
    const r = await adminPost<{ version?: number; updated?: string; apps?: AdminRow[] }>('recommend-catalog', {});
    version.value = r.version; updated.value = r.updated || ''; apps.value = Array.isArray(r.apps) ? r.apps : [];
  } catch (e) { error.value = e instanceof Error ? e.message : '读取失败'; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
function newEntry() { editing.value = -1; Object.assign(entry, { id: '', name: '', category: category.value || 'other', url: '', icon: '', summary: '', aliases: [], enabled: true }); dialog.value = true; }
function edit(row: AdminRow) {
  editing.value = apps.value.indexOf(row);
  Object.assign(entry, { id: String(row.id || ''), name: String(row.name || ''), category: String(row.category || 'other'), url: String(row.url || ''), icon: String(row.icon || ''), summary: String(row.summary || ''), aliases: Array.isArray(row.aliases) ? row.aliases.map(String) : [], enabled: Boolean(row.enabled) });
  dialog.value = true;
}
function applyEntry() {
  if (!entry.id.trim() || !entry.name.trim()) { ElMessage.warning('条目 ID 和名称必填'); return false; }
  const aliases = [...new Set(entry.aliases.map((value) => value.trim()).filter(Boolean))];
  const item: AdminRow = editing.value >= 0 ? { ...apps.value[editing.value], ...entry, aliases } : { ...entry, aliases };
  if (editing.value < 0) apps.value.push(item); else apps.value.splice(editing.value, 1, item);
  dialog.value = false;
  return true;
}
async function applyAndSave() {
  if (!applyEntry()) return;
  await saveCatalog();
}
async function saveCatalog() {
  saving.value = true;
  try {
    const result = await adminPost<{ ok: boolean }>('recommend-catalog-save', { payload: { version: version.value, updated: updated.value, apps: apps.value }, note: note.value || undefined });
    if (result.ok !== true) throw new Error('服务端未确认保存');
    ElMessage.success('目录已保存'); await loadCatalog();
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '保存失败'); }
  finally { saving.value = false; }
}
async function remove(row: AdminRow) {
  try {
    await ElMessageBox.confirm(`确认删除目录项 ${String(row.id)}？`, '删除目录项', { type: 'warning' });
    const r = await adminPost<{ ok: boolean }>('recommend-catalog-delete', { id: row.id as string | number });
    if (r.ok !== true) throw new Error('服务端未确认删除');
    ElMessage.success('目录项已删除'); await loadCatalog();
  } catch (e) { if (e instanceof Error && e.message) ElMessage.error(e.message); }
}
async function loadHistory() {
  historyOpen.value = true; historyLoading.value = true;
  try {
    const r = await adminPost<{ items: AdminRow[] }>('recommend-catalog-history', { limit: 50, offset: 0 });
    historyRows.value = r.items || [];
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '版本历史读取失败'); }
  finally { historyLoading.value = false; }
}
async function rollback(row: AdminRow) {
  try {
    await ElMessageBox.confirm(`确认把目录回滚到版本记录 #${String(row.id)}（目录版本 ${String(row.version)}）？会生成新的目录版本并立即对在线客户端生效。`, '回滚目录', { type: 'warning' });
    const r = await adminPost<{ ok: boolean }>('recommend-catalog-rollback', { version_id: row.id as string | number, note: `rollback to ${String(row.version)}` });
    if (r.ok !== true) throw new Error('服务端未确认回滚');
    ElMessage.success('目录已回滚'); await loadCatalog(); await loadHistory();
  } catch (e) { if (e instanceof Error && e.message) ElMessage.error(e.message); }
}
onMounted(() => void loadCatalog());
</script>

<style scoped>
.rec-page { padding-bottom: 20px; }
.catalog { margin: 8px; }
.line, .line > div, .save-line { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.line { justify-content: space-between; }
.save-line { margin-top: 14px; }
.meta { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
