<template>
  <section>
    <el-radio-group v-if="canReviewAmbassadors" v-model="section" :disabled="reviewBusy" class="sponsor-sections">
      <el-radio-button value="sponsors">赞助审核与榜单</el-radio-button>
      <el-radio-button value="ambassadors">推广大使审核</el-radio-button>
    </el-radio-group>
    <el-alert v-if="roleError" :title="roleError" type="warning" :closable="false" show-icon>
      <el-button link type="primary" :loading="roleLoading" @click="loadRole">重试权限检查</el-button>
    </el-alert>
    <PromotionAmbassadorReview
      v-if="section === 'ambassadors' && canReviewAmbassadors"
      @busy-change="reviewBusy = $event"
      @forbidden="onAmbassadorForbidden"
    />
    <AdminWorkbench v-else title="赞助审核与榜单" subtitle="表格里可直接通过/驳回/重开申报、隐藏/显示榜单条目；其他操作只需选中行后填表" :views="views" :actions="actions" />
  </section>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { adminPost, type AdminActionSpec, type AdminMe, type AdminRowAction, type AdminViewSpec } from '@/api/admin';
import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';
import useUserStore from '@/stores/modules/user';
import PromotionAmbassadorReview from './PromotionAmbassadorReview.vue';

const userStore = useUserStore();
const section = ref('sponsors');
const reviewBusy = ref(false);
const adminRole = ref('');
const roleError = ref('');
const roleLoading = ref(false);
const canReviewAmbassadors = computed(() => ['sponsor', 'superadmin'].includes(adminRole.value));
let roleRequest = 0;
async function loadRole() {
  const request = ++roleRequest;
  roleLoading.value = true;
  roleError.value = '';
  try {
    const result = await adminPost<AdminMe>('admin-me');
    if (request !== roleRequest) return;
    adminRole.value = result.role;
    if (!canReviewAmbassadors.value) section.value = 'sponsors';
  } catch {
    if (request !== roleRequest) return;
    adminRole.value = '';
    section.value = 'sponsors';
    roleError.value = '推广大使审核权限读取失败，请重试。';
  } finally {
    if (request === roleRequest) roleLoading.value = false;
  }
}
function onAmbassadorForbidden() {
  adminRole.value = '';
  section.value = 'sponsors';
  reviewBusy.value = false;
  roleError.value = '当前账号没有推广大使审核权限，请联系管理员或重新检查权限。';
}
watch(() => userStore.token, () => {
  adminRole.value = '';
  section.value = 'sponsors';
  reviewBusy.value = false;
  void loadRole();
}, { immediate: true });
onBeforeUnmount(() => { roleRequest++; });

const claimStatus = [{ label: '待核对', value: 'pending' }, { label: '已通过', value: 'approved' }, { label: '已驳回', value: 'rejected' }, { label: '全部', value: 'all' }];
const reasonOptions = [
  { label: '常规核对通过', value: '后台核对通过' }, { label: '金额已核实', value: '金额已核实' }, { label: '资料已核实', value: '资料已核实' },
];
function localIso(date = new Date()) {
  const pad = (value: number) => String(value).padStart(2, '0');
  const offset = -date.getTimezoneOffset();
  const sign = offset >= 0 ? '+' : '-';
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}${sign}${pad(Math.floor(Math.abs(offset) / 60))}:${pad(Math.abs(offset) % 60)}`;
}
const claimActions: AdminRowAction[] = [
  { label: '通过', action: 'sponsor-claim-review-v2', when: (row) => row.status === 'pending', payload: (row) => ({ id: row.id, action: 'approve', confirmed_amount: Number(row.claimed_amount ?? 0), payment_time: localIso(), note: '后台核对通过' }), fields: (row) => [
    { key: 'confirmed_amount', label: '确认金额（元）', type: 'number', required: true, min: 0.01, max: 100000000, placeholder: `申报金额 ${String(row.claimed_amount ?? 0)}` },
    { key: 'payment_time', label: '到账时间', type: 'datetime', required: true },
    { key: 'note', label: '审核理由', type: 'select', options: reasonOptions, allowCreate: true, placeholder: '选择或输入理由' },
  ], confirm: (row) => `确认通过 ${String(row.name || row.owner || '申报人')} 的赞助申报？申报金额：${String(row.claimed_amount ?? 0)} 元` },
  { label: '驳回', action: 'sponsor-claim-review-v2', dangerous: true, when: (row) => row.status === 'pending', payload: (row) => ({ id: row.id, action: 'reject', note: '后台驳回' }), fields: [{ key: 'note', label: '驳回理由', type: 'select', options: [{ label: '金额/资料不符', value: '金额或资料不符' }, { label: '无法核实', value: '无法核实' }], allowCreate: true, required: true }], confirm: (row) => `确认驳回 ${String(row.name || row.owner || '申报人')} 的赞助申报？申报金额：${String(row.claimed_amount ?? 0)} 元` },
  { label: '重开', action: 'sponsor-claim-reopen', dangerous: true, when: (row) => row.status !== 'pending', payload: (row) => ({ id: row.id, reason: '后台重开' }), fields: [{ key: 'reason', label: '重开理由', type: 'select', options: [{ label: '补充资料后重审', value: '补充资料后重审' }, { label: '重新核对金额', value: '重新核对金额' }], allowCreate: true, required: true }], confirm: (row) => `确认重开 ${String(row.name || row.owner || '申报人')} 的赞助申报？原申报金额：${String(row.claimed_amount ?? 0)} 元` },
];
const entryActions: AdminRowAction[] = [
  { label: '编辑', action: 'sponsor-entry-update', payload: (row) => ({ id: row.id, name: String(row.name || ''), amount_yuan: Number(row.amount_yuan || 0), note: String(row.note || ''), anonymous: Boolean(row.anonymous), hidden: Boolean(row.hidden) }), fields: [
    { key: 'name', label: '显示名称', required: true }, { key: 'amount_yuan', label: '金额（元）', type: 'number', required: true, min: 0, max: 100000 },
    { key: 'note', label: '备注', type: 'textarea' }, { key: 'anonymous', label: '匿名', type: 'switch' }, { key: 'hidden', label: '隐藏', type: 'switch' },
  ] },
  { label: (row) => row.hidden ? '显示' : '隐藏', action: 'sponsor-entry-update', payload: (row) => ({ id: row.id, hidden: !row.hidden }), confirm: (row) => row.hidden ? '确认在赞助榜显示该条目？' : '确认隐藏该赞助榜条目？' },
  { label: '删除', action: 'sponsor-entry-delete', dangerous: true, payload: (row) => ({ id: row.id }), confirm: (row) => `确认删除 ${String(row.name || row.owner || '该条目')} 的赞助榜条目？` },
];
const views: AdminViewSpec[] = [
  { label: '赞助申报', action: 'sponsor-claims-v2', detailAction: 'sponsor-claim-detail', statusOptions: claimStatus, rowActions: claimActions },
  { label: '赞助榜条目', action: 'sponsor-entries', detailAction: 'sponsor-entry-detail', rowActions: entryActions },
];
const actions: AdminActionSpec[] = [];
</script>
<style scoped>
.sponsor-sections { margin: 14px 14px 0; }
</style>
