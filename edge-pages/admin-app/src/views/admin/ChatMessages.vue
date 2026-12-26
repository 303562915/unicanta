<template>
  <section class="chat-messages-page">
    <header class="page-head">
      <div><h2>群消息</h2><p>按群查看消息，支持搜索、状态筛选、撤回与恢复；从群组列表点“消息”可直接定位到该群</p></div>
      <el-button :icon="Refresh" :loading="loading" @click="refreshAll">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" show-icon closable @close="error = ''" />
    <el-card shadow="never" class="work-card">
      <div class="toolbar">
        <el-select v-model="groupId" clearable filterable placeholder="选择群组（留空看全部）" style="width: 280px" @change="searchNow">
          <el-option v-for="group in groups" :key="group.id" :label="`${group.title || '未命名群'} (#${group.id})`" :value="String(group.id)" />
        </el-select>
        <el-select v-model="status" clearable placeholder="消息状态" style="width: 140px" @change="searchNow">
          <el-option label="可见" value="visible" /><el-option label="已撤回" value="removed" />
        </el-select>
        <el-input v-model="search" clearable placeholder="消息内容 / 发送者 / ID" style="width: 240px" @keyup.enter="searchNow" @clear="searchNow" />
        <el-button type="primary" :icon="Search" @click="searchNow">查询</el-button>
        <span class="total">共 {{ total }} 条</span>
      </div>

      <el-card v-if="groupInfo" shadow="never" class="group-card">
        <template #header><div class="group-card-head"><span>群信息</span><el-button link type="primary" @click="openGroupEdit">修改群资料</el-button></div></template>
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="群名称">{{ groupInfo.title || '—' }}</el-descriptions-item>
          <el-descriptions-item label="群 ID">{{ groupInfo.id }}</el-descriptions-item>
          <el-descriptions-item label="成员数">{{ groupInfo.member_count ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="消息数">{{ groupInfo.message_count ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ time(groupInfo.created_at) }}</el-descriptions-item>
          <el-descriptions-item label="最后消息">{{ time(groupInfo.last_message_at) }}</el-descriptions-item>
          <el-descriptions-item label="简介" :span="2">{{ groupInfo.intro || '—' }}</el-descriptions-item>
          <el-descriptions-item label="公告" :span="2">{{ groupInfo.announcement || '—' }}</el-descriptions-item>
        </el-descriptions>
      </el-card>

      <el-table v-loading="loading" :data="rows" stripe border class="responsive-table">
        <el-table-column prop="id" label="消息 ID" width="120" />
        <el-table-column prop="conversation_id" label="群 ID" width="90" />
        <el-table-column label="发送者" min-width="150">
          <template #default="{ row }">{{ row.sender_name || row.sender || '—' }} <span class="muted">#{{ row.sender }}</span></template>
        </el-table-column>
        <el-table-column prop="body" label="内容" min-width="300" show-overflow-tooltip />
        <el-table-column prop="kind" label="类型" width="90" />
        <el-table-column label="时间" min-width="170"><template #default="{ row }">{{ time(row.created_at) }}</template></el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }"><el-tag :type="row.removed ? 'danger' : 'success'">{{ row.removed ? '已撤回' : '可见' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link :type="row.removed ? 'success' : 'warning'" :loading="actingId === row.id" @click="toggleRemoved(row)">{{ row.removed ? '恢复消息' : '撤回消息' }}</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty :description="error ? '加载失败' : '暂无消息'" /></template>
      </el-table>
      <div class="pager" v-if="total > 0">
        <el-pagination background layout="total, sizes, prev, pager, next" :total="total" :page-size="limit" :current-page="Math.floor(offset / limit) + 1" :page-sizes="[10, 20, 50, 100]" @size-change="changeLimit" @current-change="changePage" />
      </div>
    </el-card>
    <el-dialog v-model="groupEditVisible" title="修改群资料" width="min(560px, 94vw)">
      <el-form label-width="84px">
        <el-form-item label="群 ID"><span>{{ groupForm.id }}</span></el-form-item>
        <el-form-item label="群名称"><el-input v-model="groupForm.title" maxlength="120" /></el-form-item>
        <el-form-item label="群简介"><el-input v-model="groupForm.intro" type="textarea" :rows="3" maxlength="600" show-word-limit /></el-form-item>
        <el-form-item label="群公告"><el-input v-model="groupForm.announcement" type="textarea" :rows="4" maxlength="2000" show-word-limit /></el-form-item>
      </el-form>
      <template #footer><el-button @click="groupEditVisible = false">取消</el-button><el-button type="primary" :loading="groupSaving" @click="saveGroupInfo">保存群资料</el-button></template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { Refresh, Search } from "@element-plus/icons-vue";
import { adminPost } from "@/api/admin";

type GroupRow = { id: string; title: string; intro: string; announcement: string; created_at: string; last_message_at: string; member_count: number; message_count: number };
type MessageRow = { id: string; conversation_id: string; sender: string; sender_name: string; body: string; kind: string; created_at: string; removed: boolean };

const route = useRoute();
const loading = ref(false); const error = ref("");
const groups = ref<GroupRow[]>([]); const groupId = ref(""); const groupInfo = ref<GroupRow | null>(null);
const status = ref(""); const search = ref("");
const rows = ref<MessageRow[]>([]); const total = ref(0); const offset = ref(0); const limit = ref(20);
const actingId = ref("");
const groupEditVisible = ref(false), groupSaving = ref(false);
const groupForm = reactive({ id: "", title: "", intro: "", announcement: "" });

function time(value?: string) { return value ? new Date(value).toLocaleString("zh-CN", { hour12: false }) : "—"; }

async function loadGroups() {
  try {
    const result = await adminPost<{ items: GroupRow[] }>("chat-groups", { limit: 200, offset: 0 });
    groups.value = result.items || [];
  } catch { groups.value = []; }
}
async function loadGroupInfo() {
  groupInfo.value = null;
  if (!groupId.value) return;
  try { groupInfo.value = await adminPost<GroupRow>("chat-group-detail", { id: groupId.value }); }
  catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "群信息读取失败"); }
}
async function loadMessages() {
  loading.value = true; error.value = "";
  try {
    const result = await adminPost<{ items: MessageRow[]; total: number }>("chat-messages", {
      group_id: groupId.value || "",
      status: status.value || undefined,
      q: search.value.trim(),
      limit: limit.value,
      offset: offset.value,
    });
    rows.value = result.items || []; total.value = Number(result.total || 0);
  } catch (reason) { error.value = reason instanceof Error ? reason.message : "读取失败"; rows.value = []; total.value = 0; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
async function refreshAll() { await loadGroups(); await loadGroupInfo(); await loadMessages(); }
function searchNow() { offset.value = 0; void loadGroupInfo(); void loadMessages(); }
function changeLimit(size: number) { limit.value = size; offset.value = 0; void loadMessages(); }
function changePage(page: number) { offset.value = (page - 1) * limit.value; void loadMessages(); }

async function toggleRemoved(row: MessageRow) {
  const text = row.removed
    ? `确认恢复消息 #${row.id}？恢复后群成员将重新可见。`
    : `确认撤回消息 #${row.id}？撤回后群成员将看不到正文。`;
  try { await ElMessageBox.confirm(text, "消息审核", { type: "warning", confirmButtonText: "确认" }); } catch { return; }
  actingId.value = row.id;
  try {
    const result = await adminPost<{ ok: boolean }>("chat-message-moderate", { id: row.id, removed: !row.removed, reason: row.removed ? "后台恢复消息" : "后台撤回消息" });
    if (result.ok !== true) throw new Error("服务端未确认");
    ElMessage.success(row.removed ? "消息已恢复" : "消息已撤回");
    await loadMessages();
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "操作失败"); }
  finally { actingId.value = ""; }
}

function openGroupEdit() {
  if (!groupInfo.value) return;
  Object.assign(groupForm, {
    id: String(groupInfo.value.id),
    title: groupInfo.value.title || "",
    intro: groupInfo.value.intro || "",
    announcement: groupInfo.value.announcement || "",
  });
  groupEditVisible.value = true;
}
async function saveGroupInfo() {
  if (!groupForm.id || !groupForm.title.trim()) { ElMessage.warning("请填写群名称"); return; }
  groupSaving.value = true;
  try {
    const result = await adminPost<{ ok: boolean }>("chat-group-update", {
      id: groupForm.id, title: groupForm.title.trim(), intro: groupForm.intro, announcement: groupForm.announcement,
    });
    if (result.ok !== true) throw new Error("服务端未确认保存");
    groupEditVisible.value = false; ElMessage.success("群资料已保存");
    await loadGroups(); await loadGroupInfo();
  } catch (reason) { ElMessage.error(reason instanceof Error ? reason.message : "保存失败"); }
  finally { groupSaving.value = false; }
}
function applyQueryGroup() {
  const value = route.query.group_id;
  if (typeof value === "string" && value !== "") groupId.value = value;
}
watch(() => route.query.group_id, (value) => {
  if (typeof value === "string" && value !== "") { groupId.value = value; searchNow(); }
});
onMounted(() => { applyQueryGroup(); void loadGroups(); void loadGroupInfo(); void loadMessages(); });
</script>

<style scoped>
.chat-messages-page { padding: 14px 8px 20px; min-width: 0; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; padding: 0 6px 10px; }
.page-head h2 { margin: 0; font-size: 18px; color: var(--el-text-color-primary); }
.page-head p { margin: 5px 0 0; color: var(--el-text-color-secondary); font-size: 13px; }
.work-card { margin-top: 6px; }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 12px; }
.total { margin-left: auto; color: var(--el-text-color-secondary); }
.group-card { margin-bottom: 12px; }
.group-card-head { display: flex; align-items: center; justify-content: space-between; }
.responsive-table { width: 100%; overflow: auto; }
.pager { display: flex; justify-content: flex-end; overflow-x: auto; margin-top: 16px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; margin-left: 4px; }
@media (max-width: 680px) { .toolbar > * { max-width: 100%; } .page-head { padding-left: 0; } }
</style>
