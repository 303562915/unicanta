<template>
  <section class="access">
    <header class="head">
      <div><h2>管理员权限</h2><p>列表只显示 SHA-256 短摘要。新增、改角色或吊销时粘贴原 token，由浏览器本地计算摘要后提交；页面不会上传或保存明文 token。</p></div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon />
    <el-card shadow="never">
      <div class="toolbar">
        <el-input v-model="q" clearable placeholder="标签 / 摘要前 8 位" style="width: 220px" @keyup.enter="search" @clear="search" />
        <el-select v-model="status" clearable placeholder="状态" style="width: 130px" @change="search">
          <el-option label="有效" value="active" /><el-option label="已吊销" value="revoked" />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button type="success" @click="openCreate">新增凭据摘要</el-button>
      </div>
      <el-table v-loading="loading" :data="rows" stripe>
        <el-table-column prop="label" label="标签" min-width="150" />
        <el-table-column prop="short_hash" label="SHA-256 短摘要" width="150" />
        <el-table-column prop="role" label="角色" width="130" />
        <el-table-column label="状态" width="100">
          <template #default="s"><el-tag :type="s.row.revoked_at ? 'danger' : 'success'">{{ s.row.revoked_at ? '已吊销' : '有效' }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="created_at" label="创建时间" min-width="175"><template #default="s">{{ time(s.row.created_at) }}</template></el-table-column>
        <el-table-column prop="revoked_at" label="吊销时间" min-width="175"><template #default="s">{{ time(s.row.revoked_at) }}</template></el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="s">
            <el-button link type="warning" :disabled="Boolean(s.row.revoked_at)" @click="setRole(s.row)">设置角色</el-button>
            <el-button link type="danger" :disabled="Boolean(s.row.revoked_at)" @click="revoke(s.row)">吊销</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败' : '无凭据记录'" /></template>
      </el-table>
      <el-pagination v-if="total !== null" class="pager" layout="total, sizes, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" :page-sizes="[10, 20, 50]" @size-change="changeSize" @current-change="page" />
    </el-card>
    <el-dialog v-model="dialog" title="新增管理员凭据摘要" width="min(580px,94vw)">
      <el-alert title="仅提交 token 的 SHA-256 摘要，不提交明文 token。" type="info" :closable="false" show-icon />
      <el-form label-width="120px" class="form">
        <el-form-item label="标签"><el-input v-model="form.label" maxlength="64" placeholder="例如：值班管理员；可留空自动生成" /></el-form-item>
        <el-form-item label="Token（推荐）"><el-input v-model="form.token_plain" type="password" show-password placeholder="粘贴 token，浏览器本地计算 SHA-256" @input="hashTokenPreview" /></el-form-item>
        <el-form-item label="SHA-256 摘要"><el-input v-model="form.token_sha256" maxlength="64" show-word-limit placeholder="也可直接粘贴 64 位十六进制摘要" /></el-form-item>
        <el-form-item label="摘要预览"><span class="hash-preview">{{ form.token_sha256 ? `${form.token_sha256.slice(0, 8)}…${form.token_sha256.slice(-8)}` : '—' }}</span></el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.role" style="width: 100%">
            <el-option v-for="item in roles" :key="item.role" :label="`${item.role} · ${item.description}`" :value="item.role" />
          </el-select>
        </el-form-item>
        <el-form-item label="理由"><el-input v-model="form.reason" maxlength="300" placeholder="可选，写入审计" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="create">创建摘要记录</el-button></template>
    </el-dialog>
    <el-dialog v-model="actionDialog" :title="actionMode === 'role' ? '设置管理员角色' : '吊销管理员凭据'" width="min(560px, 94vw)">
      <el-descriptions v-if="actionRow" :column="1" border size="small" class="action-target">
        <el-descriptions-item label="标签">{{ actionRow.label || '—' }}</el-descriptions-item>
        <el-descriptions-item label="短摘要">{{ actionRow.short_hash || '—' }}</el-descriptions-item>
        <el-descriptions-item label="当前角色">{{ actionRow.role || '—' }}</el-descriptions-item>
      </el-descriptions>
      <el-alert title="接口需要完整 SHA-256 摘要，列表只返回短摘要。请粘贴对应 token 自动计算；也可直接粘贴完整摘要。" type="info" :closable="false" show-icon />
      <el-form label-width="110px" class="form">
        <el-form-item label="Token"><el-input v-model="actionForm.token_plain" type="password" show-password placeholder="粘贴 token 后自动计算摘要" @input="hashActionToken" /></el-form-item>
        <el-form-item label="完整摘要"><el-input v-model="actionForm.token_sha256" maxlength="64" show-word-limit placeholder="64 位 SHA-256 摘要" /></el-form-item>
        <el-form-item v-if="actionMode === 'role'" label="新角色">
          <el-select v-model="actionForm.role" style="width: 100%">
            <el-option v-for="item in roles" :key="item.role" :label="`${item.role} · ${item.description}`" :value="item.role" />
          </el-select>
        </el-form-item>
        <el-form-item label="理由"><el-input v-model="actionForm.reason" maxlength="300" placeholder="写入审计（可选）" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="actionDialog = false">取消</el-button><el-button :type="actionMode === 'role' ? 'primary' : 'danger'" :loading="actionSaving" @click="confirmAccessAction">确认{{ actionMode === 'role' ? '设置角色' : '吊销' }}</el-button></template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Refresh } from '@element-plus/icons-vue';
import { adminPost, type AdminRow, type PageResult } from '@/api/admin';

type RoleItem = { role: string; description: string };
const roles = ref<RoleItem[]>([
  { role: 'superadmin', description: '完整管理权限' }, { role: 'system', description: '系统配置/诊断/积分/工具' },
  { role: 'content', description: '社区内容/推荐/修正' }, { role: 'airport', description: '机场、评价与科研助手申请审核（含非系统应用清单）' },
  { role: 'sponsor', description: '赞助审核与榜单' }, { role: 'readonly', description: '只读查看' },
]);
const loading = ref(false), saving = ref(false), error = ref('');
const q = ref(''), status = ref('');
const rows = ref<AdminRow[]>([]), total = ref<number | null>(null), offset = ref(0), limit = ref(20);
const dialog = ref(false);
const hashSequence = ref(0);
const form = reactive({ label: '', token_plain: '', token_sha256: '', role: 'readonly', reason: '' });
const actionDialog = ref(false), actionSaving = ref(false), actionMode = ref<'role' | 'revoke'>('role');
const actionRow = ref<AdminRow | null>(null);
const actionForm = reactive({ token_plain: '', token_sha256: '', role: 'readonly', reason: '' });
const actionHashSequence = ref(0);

function time(value?: unknown) { return value ? new Date(String(value)).toLocaleString('zh-CN', { hour12: false }) : '—'; }
async function load() {
  loading.value = true; error.value = '';
  try {
    const r = await adminPost<PageResult<AdminRow>>('access-list', { q: q.value, status: status.value || undefined, limit: limit.value, offset: offset.value });
    rows.value = r.items || []; total.value = r.total ?? 0;
  } catch (e) { error.value = e instanceof Error ? e.message : '读取失败'; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
function search() { offset.value = 0; void load(); }
function page(p: number) { offset.value = (p - 1) * limit.value; void load(); }
function changeSize(size: number) { limit.value = size; offset.value = 0; void load(); }
function openCreate() { hashSequence.value++; Object.assign(form, { label: '', token_plain: '', token_sha256: '', role: 'readonly', reason: '' }); dialog.value = true; }
async function digestToken(token: string): Promise<string | null> {
  if (!globalThis.crypto?.subtle) { ElMessage.error('当前浏览器环境不支持本地 SHA-256 计算'); return null; }
  try {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token));
    return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
  } catch {
    ElMessage.error('本地摘要计算失败，请重试');
    return null;
  }
}
async function hashTokenPreview() {
  const token = form.token_plain; const sequence = ++hashSequence.value;
  if (!token) { form.token_sha256 = ''; return; }
  const hash = await digestToken(token);
  if (!hash || sequence !== hashSequence.value) return;
  form.token_sha256 = hash;
  if (!form.label.trim()) form.label = `管理员 ${hash.slice(0, 8)}`;
}
async function hashActionToken() {
  const token = actionForm.token_plain; const sequence = ++actionHashSequence.value;
  if (!token) { actionForm.token_sha256 = ''; return; }
  const hash = await digestToken(token);
  if (!hash || sequence !== actionHashSequence.value) return;
  actionForm.token_sha256 = hash;
}
async function create() {
  if (!form.label.trim()) form.label = form.token_sha256 ? `管理员 ${form.token_sha256.slice(0, 8)}` : '';
  if (!form.label.trim()) { ElMessage.warning('请填写标签或先粘贴 token'); return; }
  if (!/^[0-9a-fA-F]{64}$/.test(form.token_sha256)) { ElMessage.error('token_sha256 必须是 64 位十六进制摘要'); return; }
  saving.value = true;
  try {
    const r = await adminPost<{ ok: boolean }>('access-create', { label: form.label.trim(), token_sha256: form.token_sha256.toLowerCase(), role: form.role, reason: form.reason || undefined });
    if (r.ok !== true) throw new Error('服务端未确认创建');
    form.token_sha256 = ''; form.token_plain = ''; dialog.value = false; ElMessage.success('摘要凭据已创建'); await load();
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '创建失败'); }
  finally { saving.value = false; }
}
function openAccessAction(row: AdminRow, mode: 'role' | 'revoke') {
  actionHashSequence.value++;
  actionRow.value = row; actionMode.value = mode;
  Object.assign(actionForm, { token_plain: '', token_sha256: '', role: String(row.role || 'readonly'), reason: '' });
  actionDialog.value = true;
}
function revoke(row: AdminRow) { openAccessAction(row, 'revoke'); }
function setRole(row: AdminRow) { openAccessAction(row, 'role'); }
async function confirmAccessAction() {
  const row = actionRow.value;
  if (!row) return;
  if (!/^[0-9a-fA-F]{64}$/.test(actionForm.token_sha256)) { ElMessage.error('需要粘贴 token 或填写完整 64 位 SHA-256 摘要'); return; }
  const hash = actionForm.token_sha256.toLowerCase();
  if (row.short_hash && hash.slice(0, 8) !== String(row.short_hash).toLowerCase()) {
    ElMessage.error('该摘要与所选记录的短摘要不一致，请确认粘贴的是对应 token'); return;
  }
  const title = actionMode.value === 'role' ? '设置角色' : '吊销凭据';
  try {
    await ElMessageBox.confirm(`确认${title}：${String(row.label || row.short_hash)}（${hash.slice(0, 8)}）？`, title, { type: 'warning', confirmButtonText: '确认' });
  } catch { return; }
  actionSaving.value = true;
  try {
    const r = actionMode.value === 'role'
      ? await adminPost<{ ok: boolean }>('access-role-set', { token_sha256: hash, role: actionForm.role, reason: actionForm.reason || '后台调整角色' })
      : await adminPost<{ ok: boolean }>('access-revoke', { token_sha256: hash, reason: actionForm.reason || '后台吊销凭据' });
    if (r.ok !== true) throw new Error('服务端未确认操作');
    actionDialog.value = false; actionForm.token_plain = ''; actionForm.token_sha256 = '';
    ElMessage.success(actionMode.value === 'role' ? '角色已更新' : '凭据已吊销'); await load();
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '操作失败'); }
  finally { actionSaving.value = false; }
}
onMounted(async () => {
  try {
    const r = await adminPost<{ roles?: RoleItem[] }>('access-roles', {});
    if (Array.isArray(r.roles) && r.roles.length) roles.value = r.roles;
  } catch { /* fall back to built-in role list */ }
  await load();
});
</script>

<style scoped>
.access { padding: 14px 8px; }
.head { display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.head h2 { margin: 0; }
.head p { color: var(--el-text-color-secondary); }
.toolbar { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.pager { justify-content: flex-end; margin-top: 14px; }
.form { margin-top: 12px; }
.hash-preview { font-family: ui-monospace, SFMono-Regular, Consolas, monospace; color: var(--el-text-color-secondary); }
.action-target { margin-bottom: 12px; }
</style>
