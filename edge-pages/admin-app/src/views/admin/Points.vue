<template><div><AdminWorkbench title="积分与兑换管理" subtitle="兑换码列表仅展示掩码、长度与领取状态；积分调整和状态更改均有理由、确认" :views="views" :actions="actions"/><el-card shadow="never" class="code-import"><template #header>兑换码批量导入（明文仅在提交请求内使用）</template><el-form inline><el-form-item label="商品"><el-select v-model="offerId" filterable clearable placeholder="选择商品" style="min-width:220px"><el-option v-for="offer in offerRows" :key="String(offer.id)" :label="`${String(offer.title || '未命名商品')} (#${String(offer.id)})`" :value="String(offer.id)" /></el-select></el-form-item><el-form-item label="理由"><el-input v-model="importReason"/></el-form-item><el-form-item label="兑换码"><el-input v-model="codesText" type="textarea" :rows="3" placeholder="每行一条" style="width:min(480px,70vw)"/></el-form-item><el-button type="danger" :loading="importing" @click="importCodes">确认导入</el-button></el-form><el-alert title="导入成功后输入框清空；兑换码不会在列表/日志中回显。" type="info" :closable="false"/></el-card></div></template>
<script setup lang="ts">
import {onMounted,ref} from 'vue';import {ElMessage,ElMessageBox} from 'element-plus';import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';import {adminPost,type AdminActionSpec,type AdminRowAction,type AdminViewSpec} from '@/api/admin';
const orderStatus=[{label:'全部',value:'all'},{label:'已完成',value:'completed'},{label:'已退款',value:'refunded'}];
const codeStatus=[{label:'全部',value:'all'},{label:'已作废',value:'voided'},{label:'已领取',value:'claimed'},{label:'未领取',value:'free'}];
const offerActions: AdminRowAction[] = [
  { label: '编辑', action: 'points-offer-save', payload: (row) => ({ id: row.id, title: String(row.title || ''), detail: String(row.detail || ''), price: Number(row.price || 1), stock: Number(row.stock || 0), kind: String(row.kind || 'other'), seller: String(row.seller || ''), seller_id: String(row.seller_id || ''), active: Number(row.active) === 1 }), fields: [
    { key: 'title', label: '商品标题', required: true }, { key: 'detail', label: '商品详情', type: 'textarea' },
    { key: 'price', label: '价格（积分）', type: 'number', required: true, min: 1, max: 5000 }, { key: 'stock', label: '库存', type: 'number', required: true, min: 0, max: 999 },
    { key: 'kind', label: '商品类型', type: 'select', required: true, options: [{ label: '机场', value: 'airport' }, { label: '邀请', value: 'invite' }, { label: '账号', value: 'account' }, { label: '其他', value: 'other' }] },
    { key: 'seller', label: '卖家名称' }, { key: 'active', label: '上架', type: 'switch' },
  ] },
  { label: (row) => Number(row.active) === 1 ? '下架' : '上架', action: 'points-offer-toggle', dangerous: true, payload: (row) => ({ id: row.id, active: Number(row.active) !== 1, reason: Number(row.active) === 1 ? '后台下架' : '后台上架' }), confirm: (row) => Number(row.active) === 1 ? '确认下架该商品？' : '确认上架该商品？' },
];
const accountActions: AdminRowAction[] = [
  { label: '调整积分', action: 'points-adjust', dangerous: true, payload: (row) => ({ user_id: row.user_id ?? row.id, delta: 0, reason: '' }), fields: [
    { key: 'delta', label: '积分变动', type: 'number', required: true, min: -100000, max: 100000 },
    { key: 'reason', label: '调整理由', type: 'select', required: true, options: [{ label: '运营补偿', value: '运营补偿' }, { label: '活动奖励', value: '活动奖励' }, { label: '人工纠正', value: '人工纠正' }], allowCreate: true, placeholder: '选择常用理由，也可输入自定义理由' },
  ], confirm: (row) => `调整用户 ${String(row.name || row.user_id || row.id)} 的积分（当前余额 ${String(row.balance ?? 0)}）？` },
];
const orderActions: AdminRowAction[] = [
  { label: '退款', action: 'points-order-update', dangerous: true, when: (row) => row.status === 'completed', payload: (row) => ({ id: row.id, status: 'refunded', reason: '后台退款核对' }), confirm: '确认把订单标记为已退款？积分不会自动退回。' },
  { label: '恢复完成', action: 'points-order-update', dangerous: true, when: (row) => row.status === 'refunded', payload: (row) => ({ id: row.id, status: 'completed', reason: '后台恢复完成' }), confirm: '确认把订单恢复为已完成？' },
];
const codeActions: AdminRowAction[] = [
  { label: '作废', action: 'points-codes-void', dangerous: true, when: (row) => Number(row.voided) !== 1 && !row.claimed_by, payload: (row) => ({ id: row.id, reason: '后台作废兑换码' }), confirm: '确认作废该兑换码？' },
];
const views:AdminViewSpec[]=[
  {label:'账户',action:'points-accounts',rowActions:accountActions},
  {label:'账本',action:'points-ledger'},
  {label:'签到',action:'points-checkins'},
  {label:'商品',action:'points-offers',rowActions:offerActions},
  {label:'订单',action:'points-orders',statusOptions:orderStatus,rowActions:orderActions},
  {label:'兑换码（脱敏）',action:'points-codes',statusOptions:codeStatus,rowActions:codeActions},
];
const actions:AdminActionSpec[]=[{label:'新建商品',action:'points-offer-save',defaults:{title:'',detail:'',price:1,stock:0,kind:'other',seller:'',seller_id:'',active:true}}];
const offerId=ref('');const importReason=ref('');const codesText=ref('');const importing=ref(false);const offerRows=ref<Record<string, unknown>[]>([]);
async function loadOffers(){try{const result=await adminPost<{items?:Record<string, unknown>[]>}>("points-offers",{active:'all',limit:200,offset:0});offerRows.value=result.items||[]}catch{offerRows.value=[]}}

onMounted(()=>{void loadOffers()});
async function importCodes(){const codes=codesText.value.split(/\r?\n/).map(x=>x.trim()).filter(Boolean);if(!offerId.value||!codes.length||!importReason.value.trim()){ElMessage.warning('需要商品 ID、兑换码和理由');return}try{await ElMessageBox.confirm(`将导入 ${codes.length} 条兑换码，请确认。`,'确认导入',{type:'warning'})}catch{return}importing.value=true;try{const result=await adminPost<{ok:boolean}>('points-codes-import',{offer_id:offerId.value,codes,reason:importReason.value.trim()});if(result.ok!==true)throw new Error('服务端未确认导入');codesText.value='';ElMessage.success('兑换码已导入')}catch(e){ElMessage.error(e instanceof Error?e.message:'导入失败')}finally{importing.value=false}}
</script><style scoped>.code-import{margin:8px}</style>
