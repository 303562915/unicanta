<template><div><AdminWorkbench title="积分与兑换管理" subtitle="兑换码列表仅展示掩码、长度与领取状态；积分调整和状态更改均有理由、确认" :views="views" :actions="actions"/><el-card shadow="never" class="code-import"><template #header>兑换码批量导入（明文仅在提交请求内使用）</template><el-form inline><el-form-item label="商品 ID"><el-input v-model="offerId"/></el-form-item><el-form-item label="理由"><el-input v-model="importReason"/></el-form-item><el-form-item label="兑换码"><el-input v-model="codesText" type="textarea" :rows="3" placeholder="每行一条" style="width:min(480px,70vw)"/></el-form-item><el-button type="danger" :loading="importing" @click="importCodes">确认导入</el-button></el-form><el-alert title="导入成功后输入框清空；兑换码不会在列表/日志中回显。" type="info" :closable="false"/></el-card></div></template>
<script setup lang="ts">
import {ref} from 'vue';import {ElMessage,ElMessageBox} from 'element-plus';import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';import {adminPost,type AdminActionSpec,type AdminRowAction,type AdminViewSpec} from '@/api/admin';
const orderStatus=[{label:'全部',value:'all'},{label:'已完成',value:'completed'},{label:'已退款',value:'refunded'}];
const codeStatus=[{label:'全部',value:'all'},{label:'已作废',value:'voided'},{label:'已领取',value:'claimed'},{label:'未领取',value:'free'}];
const offerActions: AdminRowAction[] = [
  { label: (row) => Number(row.active) === 1 ? '下架' : '上架', action: 'points-offer-toggle', dangerous: true, payload: (row) => ({ id: row.id, active: Number(row.active) !== 1, reason: Number(row.active) === 1 ? '后台下架' : '后台上架' }), confirm: (row) => Number(row.active) === 1 ? '确认下架该商品？' : '确认上架该商品？' },
];
const orderActions: AdminRowAction[] = [
  { label: '退款', action: 'points-order-update', dangerous: true, when: (row) => row.status === 'completed', payload: (row) => ({ id: row.id, status: 'refunded', reason: '后台退款核对' }), confirm: '确认把订单标记为已退款？积分不会自动退回。' },
  { label: '恢复完成', action: 'points-order-update', dangerous: true, when: (row) => row.status === 'refunded', payload: (row) => ({ id: row.id, status: 'completed', reason: '后台恢复完成' }), confirm: '确认把订单恢复为已完成？' },
];
const codeActions: AdminRowAction[] = [
  { label: '作废', action: 'points-codes-void', dangerous: true, when: (row) => Number(row.voided) !== 1 && !row.claimed_by, payload: (row) => ({ id: row.id, reason: '后台作废兑换码' }), confirm: '确认作废该兑换码？' },
];
const views:AdminViewSpec[]=[
  {label:'账户',action:'points-accounts'},
  {label:'账本',action:'points-ledger'},
  {label:'签到',action:'points-checkins'},
  {label:'商品',action:'points-offers',rowActions:offerActions},
  {label:'订单',action:'points-orders',statusOptions:orderStatus,rowActions:orderActions},
  {label:'兑换码（脱敏）',action:'points-codes',statusOptions:codeStatus,rowActions:codeActions},
];
const actions:AdminActionSpec[]=[{label:'调整积分',action:'points-adjust',defaults:{user_id:'',delta:0,reason:'',idempotency_key:''},dangerous:true},{label:'商品上架',action:'points-offer-toggle',defaults:{id:'',active:true,reason:''},dangerous:true},{label:'商品下架',action:'points-offer-toggle',defaults:{id:'',active:false,reason:''},dangerous:true},{label:'保存商品',action:'points-offer-save',defaults:{id:'',title:'',detail:'',price:0,stock:0,kind:'other',seller:'',seller_id:'',active:true}},{label:'更新订单状态',action:'points-order-update',defaults:{id:'',status:'completed',reason:''},dangerous:true},{label:'兑换码作废',action:'points-codes-void',defaults:{id:'',reason:''},dangerous:true}];
const offerId=ref('');const importReason=ref('');const codesText=ref('');const importing=ref(false);
async function importCodes(){const codes=codesText.value.split(/\r?\n/).map(x=>x.trim()).filter(Boolean);if(!offerId.value||!codes.length||!importReason.value.trim()){ElMessage.warning('需要商品 ID、兑换码和理由');return}try{await ElMessageBox.confirm(`将导入 ${codes.length} 条兑换码，请确认。`,'确认导入',{type:'warning'})}catch{return}importing.value=true;try{const result=await adminPost<{ok:boolean}>('points-codes-import',{offer_id:offerId.value,codes,reason:importReason.value.trim()});if(result.ok!==true)throw new Error('服务端未确认导入');codesText.value='';ElMessage.success('兑换码已导入')}catch(e){ElMessage.error(e instanceof Error?e.message:'导入失败')}finally{importing.value=false}}
</script><style scoped>.code-import{margin:8px}</style>
