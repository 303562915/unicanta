<template><AdminWorkbench title="审计日志" subtitle="按操作者、业务域、动作与时间追踪管理变更；详情保留前后摘要；统计与管理员信息在更多操作中查看" :views="[{label:'审计记录',action:'audit-log',detailAction:'audit-detail'}]" :actions="[{label:'审计统计',action:'audit-stats',readOnly:true},{label:'当前管理员',action:'admin-me',readOnly:true}]" /></template>
<script setup lang="ts">import AdminWorkbench from '@/components/admin/AdminWorkbench.vue';</script>
