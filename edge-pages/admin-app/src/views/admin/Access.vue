<template>
  <section class="access">
    <header class="head">
      <div><h2>管理员权限</h2><p>列表只显示 SHA-256 短摘要；吊销与改角色需输入完整 64 位 SHA-256 摘要。页面不接受或显示明文 token。</p></div>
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
        <el-form-item label="标签"><el-input v-model="form.label" maxlength="64" /></el-form-item>
        <el-form-item label="token_sha256"><el-input v-model="form.token_sha256" maxlength="64" show-word-limit placeholder="64 位小写十六进制 SHA-256 摘要" /></el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.role" style="width: 100%">
            <el-option v-for="item in roles" :key="item.role" :label="`${item.role} · ${item.description}`" :value="item.role" />
          </el-select>
        </el-form-item>
        <el-form-item label="理由"><el-input v-model="form.reason" maxlength="300" placeholder="可选，写入审计" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="create">创建摘要记录</el-button></template>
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
  { role: 'content', description: '社区内容/推荐/修正' }, { role: 'airport', description: '机场与评价' },
  { role: 'sponsor', description: '赞助审核与榜单' }, { role: 'readonly', description: '只读查看' },
]);
const loading = ref(false), saving = ref(false), error = ref('');
const q = ref(''), status = ref('');
const rows = ref<AdminRow[]>([]), total = ref<number | null>(null), offset = ref(0), limit = ref(20);
const dialog = ref(false);
const form = reactive({ label: '', token_sha256: '', role: 'readonly', reason: '' });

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
function openCreate() { Object.assign(form, { label: '', token_sha256: '', role: 'readonly', reason: '' }); dialog.value = true; }
async function create() {
  if (!form.label.trim()) { ElMessage.warning('请填写标签'); return; }
  if (!/^[0-9a-fA-F]{64}$/.test(form.token_sha256)) { ElMessage.error('token_sha256 必须是 64 位十六进制摘要'); return; }
  saving.value = true;
  try {
    const r = await adminPost<{ ok: boolean }>('access-create', { label: form.label.trim(), token_sha256: form.token_sha256.toLowerCase(), role: form.role, reason: form.reason || undefined });
    if (r.ok !== true) throw new Error('服务端未确认创建');
    form.token_sha256 = ''; dialog.value = false; ElMessage.success('摘要凭据已创建'); await load();
  } catch (e) { ElMessage.error(e instanceof Error ? e.message : '创建失败'); }
  finally { saving.value = false; }
}
async function askHash(row: AdminRow, actionLabel: string): Promise<string | null> {
  try {
    const result = await ElMessageBox.prompt(`请输入 ${String(row.label || '')}（短摘要 ${String(row.short_hash || '')}）的完整 64 位 SHA-256 摘要，用于${actionLabel}。`, actionLabel, { inputPattern: /^[0-9a-fA-F]{64}$/, inputErrorMessage: '必须是 64 位十六进制 SHA-256 摘要', inputPlaceholder: '完整 SHA-256 摘要' });
    return result.value.toLowerCase();
  } catch { return null; }
}
async function revoke(row: AdminRow) {
  const hash = await askHash(row, '吊销凭据'); if (!hash) return;
  try {
    await ElMessageBox.confirm(`确认吊销 ${String(row.label || row.short_hash)}？`, '吊销凭据', { type: 'warning' });
    const r = await adminPost<{ ok: boolean }>('access-revoke', { token_sha256: hash });
    if (r.ok !== true) throw new Error('服务端未确认吊销');
    ElMessage.success('凭据已吊销'); await load();
  } catch (e) { if (e instanceof Error && e.message) ElMessage.error(e.message); }
}
async function setRole(row: AdminRow) {
  const hash = await askHash(row, '设置角色'); if (!hash) return;
  try {
    const result = await ElMessageBox.prompt(`新角色（${roles.value.map((item) => item.role).join(' / ')}）`, '设置管理员角色', { inputValue: String(row.role || 'readonly'), inputPattern: new RegExp(`^(${roles.value.map((item) => item.role).join('|')})$`), inputErrorMessage: '请选择有效角色' });
    const r = await adminPost<{ ok: boolean }>('access-role-set', { token_sha256: hash, role: result.value });
    if (r.ok !== true) throw new Error('服务端未确认角色变更');
    ElMessage.success('角色已更新'); await load();
  } catch (e) { if (e instanceof Error && e.message) ElMessage.error(e.message); }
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
</style>
