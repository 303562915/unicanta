<template>
  <section class="system">
    <header class="head">
      <div><h2>系统配置与发布</h2><p>新建配置契约，客户端尚未消费。配置操作保留服务端版本，发布/回滚仅写入后台配置表。</p></div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon />
    <el-alert title="新建配置契约，客户端尚未消费：下方通用系统配置的发布/回滚不会影响 App 行为，需客户端接入后才会生效。" type="warning" :closable="false" show-icon />
    <div class="grid">
      <el-card shadow="never">
        <template #header>发布信息（只读）</template>
        <el-descriptions v-if="release" :column="1" border>
          <el-descriptions-item label="稳定版">{{ fmtRelease(release.stable) }}</el-descriptions-item>
          <el-descriptions-item label="开发版">{{ fmtRelease(release.development) }}</el-descriptions-item>
          <el-descriptions-item label="抓取时间">{{ release.fetched_at || '—' }}</el-descriptions-item>
          <el-descriptions-item label="来源状态">
            <div v-for="(source, index) in release.sources_ok || []" :key="index" class="source-line">
              <el-tag :type="source.ok ? 'success' : 'danger'" size="small">{{ source.ok ? '可用' : (source.error || '失败') }}</el-tag>
              <span>{{ source.url }}</span>
            </div>
            <span v-if="!(release.sources_ok || []).length">—</span>
          </el-descriptions-item>
        </el-descriptions>
        <el-empty v-else description="暂无发布信息" />
      </el-card>
      <el-card shadow="never">
        <template #header>配置源清单（只读）</template>
        <el-table :data="inventory" stripe>
          <el-table-column prop="label" label="配置源" min-width="130" />
          <el-table-column prop="source" label="来源" min-width="180" show-overflow-tooltip />
          <el-table-column label="可编辑" width="80"><template #default="s">{{ s.row.editable ? '是' : '否' }}</template></el-table-column>
          <el-table-column label="已消费" width="80"><template #default="s">{{ s.row.consumed ? '是' : '否' }}</template></el-table-column>
          <el-table-column prop="note" label="说明" min-width="200" show-overflow-tooltip />
        </el-table>
        <el-empty v-if="!inventory.length" description="清单为空" />
      </el-card>
    </div>
    <el-card shadow="never" class="config">
      <template #header>系统配置（通用配置表）</template>
      <div class="toolbar">
        <el-input v-model="q" placeholder="配置 key / 说明" clearable @keyup.enter="searchConfigs" @clear="searchConfigs" />
        <el-select v-model="published" clearable placeholder="发布状态" @change="searchConfigs">
          <el-option label="已发布" :value="true" /><el-option label="草稿" :value="false" />
        </el-select>
        <el-button type="primary" @click="searchConfigs">查询</el-button>
        <el-button @click="newConfig">新建配置</el-button>
        <span class="note">{{ configNote }}</span>
      </div>
      <el-table v-loading="loading" :data="items" stripe>
        <el-table-column prop="key" label="Key" min-width="150" />
        <el-table-column prop="description" label="说明" min-width="180" show-overflow-tooltip />
        <el-table-column label="发布状态" width="100"><template #default="s"><el-tag :type="s.row.published ? 'success' : 'info'">{{ s.row.published ? '已发布' : '草稿' }}</el-tag></template></el-table-column>
        <el-table-column label="客户端消费" width="110"><template #default="s"><el-tag type="warning">尚未消费</el-tag></template></el-table-column>
        <el-table-column prop="updated_at" label="更新时间" min-width="175"><template #default="s">{{ time(s.row.updated_at) }}</template></el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="s">
            <el-button link @click="edit(s.row)">编辑</el-button>
            <el-button link type="primary" @click="history(s.row)">历史</el-button>
            <el-button link type="success" @click="publish(s.row, true)">发布</el-button>
            <el-button link type="warning" @click="publish(s.row, false)">撤回</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败' : '暂无配置'" /></template>
      </el-table>
      <el-pagination v-if="total !== null" class="pager" layout="total, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" @current-change="page" />
    </el-card>
    <el-dialog v-model="dialog" :title="editing ? '编辑系统配置' : '新建系统配置（新建配置契约，客户端尚未消费）'" width="min(680px,94vw)">
      <el-form label-width="100px">
        <el-form-item label="Key"><el-input v-model="form.key" :disabled="editing" placeholder="小写字母/数字/._-，最长 80" /></el-form-item>
        <el-form-item label="Value JSON"><el-input v-model="form.value" type="textarea" :rows="8" /></el-form-item>
        <el-form-item label="说明"><el-input v-model="form.description" maxlength="300" /></el-form-item>
        <el-form-item label="变更备注"><el-input v-model="form.note" maxlength="300" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
    <el-drawer v-model="historyOpen" title="配置历史" size="min(760px,94vw)">
      <el-table v-loading="historyLoading" :data="historyRows">
        <el-table-column prop="id" label="版本 ID" width="100" />
        <el-table-column prop="created_at" label="时间" min-width="170"><template #default="s">{{ time(s.row.created_at) }}</template></el-table-column>
        <el-table-column prop="actor" label="操作者" width="110" />
        <el-table-column prop="note" label="备注" min-width="160" show-overflow-tooltip />
        <el-table-column label="操作" width="130"><template #default="s"><el-button type="warning" link @click="rollback(s.row)">回滚到此版本</el-button></template></el-table-column>
        <template #empty><el-empty description="无历史版本" /></template>
      </el-table>
    </el-drawer>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Refresh } from '@element-plus/icons-vue';
import { adminPost, type AdminRow, type PageResult } from '@/api/admin';

type ReleaseSource = { url?: string; ok?: boolean; error?: string };
type ReleaseInfo = { stable: unknown; development: unknown; fetched_at: string; sources_ok?: ReleaseSource[] };
const loading = ref(false), saving = ref(false), error = ref('');
const release = ref<ReleaseInfo>();
const inventory = ref<AdminRow[]>([]);
const items = ref<AdminRow[]>([]);
const configNote = ref('');
const q = ref('');
const published = ref<boolean | undefined>(undefined);
const offset = ref(0), limit = ref(20), total = ref<number | null>(null);
const dialog = ref(false), editing = ref(false);
const historyOpen = ref(false), historyLoading = ref(false), historyRows = ref<AdminRow[]>([]), historyKey = ref('');
const form = reactive({ key: '', value: '{}', description: '', note: '' });

function time(value?: unknown) { return value ? new Date(String(value)).toLocaleString('zh-CN', { hour12: false }) : '—'; }
function fmtRelease(value: unknown) {
  if (!value) return '不可用';
  if (typeof value === 'string') return value;
  if (typeof value === 'object') {
    const obj = value as Record<string, unknown>;
    const name = obj.version_name || obj.name || obj.tag_name || obj.tag;
    const code = obj.version_code || obj.build_number;
    return [name, code].filter(Boolean).join(' · ') || JSON.stringify(value);
  }
  return String(value);
}
async function load() {
  loading.value = true; error.value = '';
  try {
    const [r, i] = await Promise.all([adminPost<ReleaseInfo>('release-info', {}), adminPost<unknown>('config-inventory', {})]);
    release.value = r;
    const inventoryObj = i && typeof i === 'object' ? i as { items?: unknown } : {};
    inventory.value = Array.isArray(i) ? i as AdminRow[] : Array.isArray(inventoryObj.items) ? inventoryObj.items as AdminRow[] : [];
  } catch (e) { error.value = e instanceof Error ? e.message : '系统信息读取失败'; ElMessage.error(error.value); }
  finally { loading.value = false; }
  await loadConfigs();
}
async function loadConfigs() {
  loading.value = true;
  try {
    const payload: Record<string, unknown> = { q: q.value, limit: limit.value, offset: offset.value };
    if (published.value !== undefined) payload.published = published.value ? '1' : '0';
    const r = await adminPost<PageResult<AdminRow> & { consumed_by_client?: boolean; note?: string }>('system-config', payload);
    items.value = r.items || [];
    total.value = r.total ?? 0;
    configNote.value = r.note || '新建配置契约，客户端尚未消费';
  } catch (e) { error.value = e instanceof Error ? e.message : '配置读取失败'; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
function searchConfigs() { offset.value = 0; void loadConfigs(); }
function page(p: number) { offset.value = (p - 1) * limit.value; void loadConfigs(); }
function newConfig() { editing.value = false; Object.assign(form, { key: '', value: '{}', description: '', note: '' }); dialog.value = true; }
function edit(row: AdminRow) { editing.value = true; Object.assign(form, { key: String(row.key || ''), value: JSON.stringify(row.value ?? null, null, 2), description: String(row.description || ''), note: '' }); dialog.value = true; }
async function save() {
  let value: unknown;
  try { value = JSON.parse(form.value); } catch { ElMessage.error('Value 必须是合法 JSON'); return; }
  if (!value || typeof value !== 'object' || Array.isArray(value)) { ElMessage.error('Value 顶层必须是 JSON 对象'); return; }
  saving.value = true;
  try {
    const r = await adminPost<{ ok: boolean }>('system-config-save', { key: form.key.trim(), value, description: form.description, note: form.note });
    if (r.ok !== true) throw new Error('服务端未确认保存');
    dialog.value = false; ElMessage.success('配置已保存（客户端尚未消费）'); await loadConfigs();
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '保存失败'); }
  finally { saving.value = false; }
}
async function publish(row: AdminRow, next: boolean) {
  try {
    await ElMessageBox.confirm(`${next ? '发布' : '撤回'}配置 ${String(row.key)}？（客户端尚未消费）`, '确认配置变更', { type: 'warning' });
    const r = await adminPost<{ ok: boolean }>('system-config-publish', { key: String(row.key), published: next });
    if (r.ok !== true) throw new Error('服务端未确认变更');
    ElMessage.success('配置状态已更新（客户端尚未消费）'); await loadConfigs();
  } catch (e) { if (e instanceof Error && e.message) ElMessage.error(e.message); }
}
async function history(row: AdminRow) {
  historyKey.value = String(row.key); historyOpen.value = true; historyLoading.value = true; historyRows.value = [];
  try { const r = await adminPost<PageResult<AdminRow>>('system-config-history', { key: historyKey.value, limit: 50, offset: 0 }); historyRows.value = r.items || []; }
  catch (e) { ElMessage.error(e instanceof Error ? e.message : '历史读取失败'); }
  finally { historyLoading.value = false; }
}
async function rollback(row: AdminRow) {
  try {
    await ElMessageBox.confirm(`回滚 ${historyKey.value} 到版本 ${String(row.id)}？`, '确认回滚', { type: 'warning' });
    const r = await adminPost<{ ok: boolean }>('system-config-rollback', { key: historyKey.value, version_id: row.id as string | number });
    if (r.ok !== true) throw new Error('服务端未确认回滚');
    ElMessage.success('配置已回滚（客户端尚未消费）'); await loadConfigs(); await history({ key: historyKey.value });
  } catch (e) { if (e instanceof Error && e.message) ElMessage.error(e.message); }
}
onMounted(() => void load());
</script>

<style scoped>
.system { padding: 14px 8px 20px; }
.head { display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.head h2 { margin: 0; }
.head p { color: var(--el-text-color-secondary); }
.grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin: 10px 0; }
.source-line { display: flex; align-items: center; gap: 6px; margin: 2px 0; overflow-wrap: anywhere; }
.config { margin-top: 10px; }
.toolbar { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; margin-bottom: 10px; }
.toolbar .el-input { width: 230px; }
.note { color: var(--el-color-warning); font-size: 12px; }
.pager { justify-content: flex-end; margin-top: 12px; }
@media (max-width: 760px) { .grid { grid-template-columns: 1fr; } }
</style>
