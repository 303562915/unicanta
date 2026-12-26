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
          <el-descriptions-item label="抓取时间">{{ time(release.fetched_at) }}</el-descriptions-item>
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
        <el-table-column label="客户端消费" width="110"><template #default><el-tag type="warning">尚未消费</el-tag></template></el-table-column>
        <el-table-column prop="updated_at" label="更新时间" min-width="175"><template #default="s">{{ time(s.row.updated_at) }}</template></el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="s">
            <el-button link @click="edit(s.row)">编辑</el-button>
            <el-button link type="primary" @click="history(s.row)">历史</el-button>
            <el-button link :type="s.row.published ? 'warning' : 'success'" @click="togglePublished(s.row)">{{ s.row.published ? '取消发布' : '发布' }}</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败' : '暂无配置'" /></template>
      </el-table>
      <el-pagination v-if="total !== null" class="pager" layout="total, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" @current-change="page" />
    </el-card>
    <el-dialog v-model="dialog" :title="editing ? '编辑系统配置' : '新建系统配置（新建配置契约，客户端尚未消费）'" width="min(680px,94vw)">
      <el-form label-width="100px">
        <el-form-item label="Key"><el-input v-model="form.key" :disabled="editing" placeholder="小写字母/数字/._-，最长 80" /></el-form-item>
        <el-form-item label="值格式"><el-radio-group v-model="form.valueMode" @change="onValueModeChange"><el-radio-button label="form">字段表单</el-radio-button><el-radio-button label="text">纯文本</el-radio-button></el-radio-group></el-form-item>
        <el-form-item label="配置值">
          <template v-if="form.valueMode === 'text'">
            <el-input v-model="form.value" placeholder="请输入文本值" />
            <el-alert title="纯文本会按 { text: 你的内容 } 保存，接口仍收到 JSON 对象。" type="info" :closable="false" style="margin-top:8px" />
          </template>
          <template v-else>
            <div class="json-rows">
              <div v-for="(row, index) in jsonRows" :key="index" class="json-row">
                <el-input v-model="row.key" placeholder="字段名" style="width: 150px" @input="syncRowsToValue" />
                <el-select v-model="row.type" style="width: 96px" @change="onRowTypeChange(row)">
                  <el-option label="文本" value="string" /><el-option label="数字" value="number" /><el-option label="开关" value="boolean" /><el-option label="JSON" value="json" />
                </el-select>
                <el-select v-if="row.type === 'boolean'" v-model="row.value" style="flex:1" @change="syncRowsToValue"><el-option label="开启" value="true" /><el-option label="关闭" value="false" /></el-select>
                <el-input v-else v-model="row.value" :placeholder="row.type === 'json' ? 'JSON 值' : row.type === 'number' ? '数字' : '值'" style="flex:1" @input="syncRowsToValue" />
                <el-button link type="danger" @click="removeJsonRow(index)">删除</el-button>
              </div>
              <el-button size="small" @click="addJsonRow">添加字段</el-button>
            </div>
            <div class="value-tools"><el-button size="small" @click="formatValue">格式化</el-button><el-button size="small" @click="validateValue">校验格式</el-button><span v-if="valueHint">{{ valueHint }}</span></div>
            <el-collapse class="advanced-config"><el-collapse-item title="高级：原始 JSON（仅确需时展开）" name="raw"><el-input v-model="form.value" type="textarea" :rows="6" @input="onRawInput" /></el-collapse-item></el-collapse>
          </template>
        </el-form-item>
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
type JsonRow = { key: string; type: 'string' | 'number' | 'boolean' | 'json'; value: string };
const form = reactive({ key: '', value: '{}', valueMode: 'form' as 'form' | 'text', description: '', note: '' });
const jsonRows = ref<JsonRow[]>([]);
const valueHint = ref('');

function rowsFromObject(value: unknown): JsonRow[] {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return [];
  return Object.entries(value as Record<string, unknown>).map(([key, item]) => {
    if (typeof item === 'number') return { key, type: 'number', value: String(item) };
    if (typeof item === 'boolean') return { key, type: 'boolean', value: String(item) };
    if (typeof item === 'string') return { key, type: 'string', value: item };
    return { key, type: 'json', value: JSON.stringify(item) };
  });
}
function syncRawToRows() {
  try {
    const parsed: unknown = JSON.parse(form.value);
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) jsonRows.value = rowsFromObject(parsed);
  } catch { /* 原始 JSON 暂时无效时保留现有字段行 */ }
}
function syncRowsToValue() {
  const value: Record<string, unknown> = {};
  for (const row of jsonRows.value) {
    const key = row.key.trim();
    if (!key) continue;
    if (row.type === 'number') {
      const number = Number(row.value);
      if (!Number.isFinite(number) || row.value.trim() === '') { valueHint.value = `字段 ${key} 不是有效数字`; form.value = ''; return; }
      value[key] = number;
    } else if (row.type === 'boolean') {
      value[key] = row.value === 'true';
    } else if (row.type === 'json') {
      try { value[key] = JSON.parse(row.value); } catch { valueHint.value = `字段 ${key} 不是有效 JSON`; form.value = ''; return; }
    } else {
      value[key] = row.value;
    }
  }
  form.value = JSON.stringify(value, null, 2);
  valueHint.value = '';
}
function onRawInput() { valueHint.value = ''; syncRawToRows(); }
function onValueModeChange(mode?: string) {
  if (mode === 'form') {
    const current = form.value;
    try {
      const parsed: unknown = JSON.parse(current);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) jsonRows.value = rowsFromObject(parsed);
      else {
        const wrapped = { text: current };
        form.value = JSON.stringify(wrapped, null, 2);
        jsonRows.value = rowsFromObject(wrapped);
      }
    } catch {
      const wrapped = { text: current };
      form.value = JSON.stringify(wrapped, null, 2);
      jsonRows.value = rowsFromObject(wrapped);
    }
  } else {
    if (form.value.trim() === '{}') { form.value = ''; valueHint.value = ''; return; }
    try {
      const parsed: unknown = JSON.parse(form.value);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed) && typeof (parsed as Record<string, unknown>).text === 'string') form.value = String((parsed as Record<string, unknown>).text);
    } catch { /* 保留当前文本 */ }
  }
  valueHint.value = '';
}
function addJsonRow() { jsonRows.value.push({ key: '', type: 'string', value: '' }); }
function onRowTypeChange(row: JsonRow) {
  if (row.type === 'boolean' && row.value !== 'true' && row.value !== 'false') row.value = 'false';
  if (row.type === 'number' && !Number.isFinite(Number(row.value))) row.value = '0';
  if (row.type === 'json') { try { JSON.parse(row.value); } catch { row.value = 'null'; } }
  syncRowsToValue();
}
function removeJsonRow(index: number) { jsonRows.value.splice(index, 1); syncRowsToValue(); }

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
function newConfig() {
  editing.value = false; valueHint.value = '';
  Object.assign(form, { key: '', value: '{}', valueMode: 'form', description: '', note: '' });
  jsonRows.value = [{ key: '', type: 'string', value: '' }];
  dialog.value = true;
}
function edit(row: AdminRow) {
  editing.value = true; valueHint.value = '';
  const raw = row.value;
  const isObject = raw !== null && typeof raw === 'object' && !Array.isArray(raw);
  const valueMode = isObject && Object.keys(raw as Record<string, unknown>).length === 1 && typeof (raw as Record<string, unknown>).text === 'string' ? 'text' : 'form';
  const json = JSON.stringify(raw ?? {}, null, 2);
  Object.assign(form, { key: String(row.key || ''), value: valueMode === 'text' ? String((raw as Record<string, unknown>).text) : json, valueMode, description: String(row.description || ''), note: '' });
  jsonRows.value = valueMode === 'form' ? rowsFromObject(raw) : [];
  dialog.value = true;
}
function parsedValue(): Record<string, unknown> | null {
  if (form.valueMode === 'text') return { text: form.value };
  try { const value: unknown = JSON.parse(form.value); if (value && typeof value === 'object' && !Array.isArray(value)) return value as Record<string, unknown>; } catch { /* shown via format/validation feedback */ }
  return null;
}
function formatValue() {
  if (form.valueMode === 'text') { valueHint.value = '纯文本会作为 text 字段保存'; return; }
  const value = parsedValue(); if (!value) { valueHint.value = 'JSON 格式无效：需要 JSON 对象'; ElMessage.error(valueHint.value); return; }
  form.value = JSON.stringify(value, null, 2);
  syncRawToRows();
  valueHint.value = 'JSON 已格式化';
}
function validateValue() {
  if (form.valueMode === 'text') { valueHint.value = '纯文本格式有效'; ElMessage.success(valueHint.value); return; }
  const value = parsedValue(); valueHint.value = value ? 'JSON 对象格式有效' : 'JSON 格式无效：需要 JSON 对象';
  if (value) ElMessage.success(valueHint.value); else ElMessage.error(valueHint.value);
}
async function save() {
  if (!form.key.trim()) { ElMessage.warning('请填写配置 Key'); return; }
  const value = parsedValue();
  if (!value) { ElMessage.error('配置值必须是合法 JSON 对象'); return; }
  saving.value = true;
  try {
    const r = await adminPost<{ ok: boolean }>('system-config-save', { key: form.key.trim(), value, description: form.description, note: form.note });
    if (r.ok !== true) throw new Error('服务端未确认保存');
    dialog.value = false; ElMessage.success('配置已保存（客户端尚未消费）'); await loadConfigs();
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '保存失败'); }
  finally { saving.value = false; }
}
async function togglePublished(row: AdminRow) {
  const key = String(row.key || ''); const next = !Boolean(row.published);
  try {
    await ElMessageBox.confirm(`确认${next ? '发布' : '取消发布'}配置「${key}」？该状态目前只记录在后台配置表，客户端尚未消费。`, next ? '确认发布' : '确认取消发布', { type: 'warning' });
    const result = await adminPost<{ ok: boolean }>('system-config-publish', { key, published: next, note: next ? '后台发布' : '后台取消发布' });
    if (result.ok !== true) throw new Error('服务端未确认状态变更');
    ElMessage.success(next ? '配置已发布' : '配置已取消发布'); await loadConfigs();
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
.value-tools { display: flex; align-items: center; gap: 8px; margin-top: 6px; color: var(--el-text-color-secondary); font-size: 12px; }
.json-rows { display: flex; flex-direction: column; gap: 8px; width: 100%; }
.json-row { display: flex; align-items: center; gap: 6px; width: 100%; }
.advanced-config { width: 100%; margin-top: 10px; }
.pager { justify-content: flex-end; margin-top: 12px; }
@media (max-width: 760px) { .grid { grid-template-columns: 1fr; } }
</style>
