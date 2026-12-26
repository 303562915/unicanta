<template>
  <section class="dashboard">
    <header class="head"><div><h2>运营概览</h2><p>真实后端统计 · 更新时间 {{ data?.generated_at ? time(data.generated_at) : '—' }}</p></div><div class="tools"><el-select v-model="range" style="width:130px" @change="load"><el-option label="最近一天" value="day"/><el-option label="最近一周" value="week"/><el-option label="最近一月" value="month"/><el-option label="自定义" value="custom"/></el-select><el-date-picker v-if="range==='custom'" v-model="dates" type="daterange" value-format="YYYY-MM-DD" @change="load"/><el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button></div></header>
    <el-alert v-if="error" :title="error" type="error" show-icon />
    <div class="cards" v-loading="loading"><el-card v-for="card in data?.cards || []" :key="card.key" shadow="never"><span>{{ card.label }}</span><strong>{{ !data ? '未加载' : card.available ? (card.value ?? 0) : '不可用' }}</strong><small>{{ card.note || (card.capped ? '统计可能受上限截断' : '') }}</small></el-card><el-empty v-if="!loading && data?.cards.length===0" description="暂无指标" /></div>
    <div class="columns">
      <el-card shadow="never">
        <template #header>待办队列</template>
        <el-empty v-if="!loading && !data?.queues.length" description="当前没有队列"/>
        <el-link v-for="queue in data?.queues || []" :key="queue.key" class="queue" type="primary" @click="go(queue.route)"><span>{{ queue.label }}</span><el-tag>{{ queue.count ?? '不可用' }}</el-tag></el-link>
      </el-card>
      <el-card shadow="never">
        <template #header>趋势（相对值）</template>
        <el-empty v-if="!loading && !data?.trend.length" description="暂无趋势数据"/>
        <div v-show="Boolean(data?.trend.length)" ref="chartRef" class="trend-chart"></div>
      </el-card>
    </div>
    <el-card shadow="never" class="recent"><template #header>最近管理审计</template><el-table v-loading="loading" :data="data?.recent_audit || []" stripe><el-table-column prop="created_at" label="时间" min-width="175"><template #default="s">{{ time(s.row.created_at) }}</template></el-table-column><el-table-column prop="actor" label="操作者"/><el-table-column prop="domain" label="业务域"/><el-table-column prop="action" label="动作"/><el-table-column prop="target_id" label="对象"/><el-table-column prop="result" label="结果"/><template #empty><el-empty description="暂无审计记录"/></template></el-table></el-card>
  </section>
</template>
<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { Refresh } from "@element-plus/icons-vue";
import * as echarts from "echarts/core";
import { LineChart } from "echarts/charts";
import { GridComponent, LegendComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import { adminPost, type DashboardData } from "@/api/admin";

echarts.use([LineChart, GridComponent, LegendComponent, TooltipComponent, CanvasRenderer]);

const router = useRouter(); function go(route: string) { if (route) void router.push(route); }
const range = ref<"day" | "week" | "month" | "custom">("week"); const dates = ref<string[] | null>(null);
const loading = ref(false); const error = ref(""); const data = ref<DashboardData>();
const chartRef = ref<HTMLDivElement | null>(null);
let chart: ReturnType<typeof echarts.init> | null = null;

function renderChart() {
  const rows = data.value?.trend || [];
  if (!rows.length || !chartRef.value) { chart?.clear(); return; }
  if (!chart) chart = echarts.init(chartRef.value);
  chart.setOption({
    color: ["#409eff", "#67c23a", "#e6a23c", "#8e6bd8"],
    tooltip: { trigger: "axis" },
    legend: { data: ["用户", "帖子", "评论", "评价"], top: 0 },
    grid: { left: 46, right: 18, top: 36, bottom: 28 },
    xAxis: { type: "category", boundaryGap: false, data: rows.map((row) => row.day), axisLabel: { hideOverlap: true } },
    yAxis: { type: "value", minInterval: 1, name: "相对值" },
    series: [
      { name: "用户", type: "line", smooth: true, symbol: "circle", symbolSize: 6, data: rows.map((row) => row.users), areaStyle: { opacity: 0.06 } },
      { name: "帖子", type: "line", smooth: true, symbol: "circle", symbolSize: 6, data: rows.map((row) => row.posts) },
      { name: "评论", type: "line", smooth: true, symbol: "circle", symbolSize: 6, data: rows.map((row) => row.comments) },
      { name: "评价", type: "line", smooth: true, symbol: "circle", symbolSize: 6, data: rows.map((row) => row.reviews) },
    ],
  }, true);
}
function resizeChart() { chart?.resize(); }
watch(data, () => { void nextTick(renderChart); });
function time(value?: string) { return value ? new Date(value).toLocaleString("zh-CN", { hour12: false }) : "—"; }
async function load() {
  loading.value = true; error.value = "";
  try {
    data.value = await adminPost<DashboardData>("dashboard", { range: range.value, ...(range.value === "custom" && dates.value ? { from: dates.value[0], to: dates.value[1] } : {}) });
  } catch (e) { error.value = e instanceof Error ? e.message : "仪表盘读取失败"; ElMessage.error(error.value); }
  finally { loading.value = false; }
}
onMounted(() => { void load(); window.addEventListener("resize", resizeChart); });
onUnmounted(() => { window.removeEventListener("resize", resizeChart); chart?.dispose(); chart = null; });
</script>
<style scoped>
.dashboard{padding:14px 8px 20px}.head{display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap}.head h2{margin:0;font-size:18px}.head p{color:var(--el-text-color-secondary);margin:5px 0 12px}.tools{display:flex;gap:8px;flex-wrap:wrap}.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(175px,1fr));gap:10px;margin:10px 0}.cards :deep(.el-card__body){display:flex;flex-direction:column;min-height:105px}.cards span,.cards small{color:var(--el-text-color-secondary)}.cards strong{font-size:26px;margin:8px 0;color:var(--el-color-primary)}.columns{display:grid;grid-template-columns:1fr 2fr;gap:10px}.columns > *{min-width:0}.queue{display:flex;width:100%;justify-content:space-between;padding:10px 0;border-bottom:1px solid var(--el-border-color-lighter)}.trend-chart{width:100%;height:300px;min-width:0}.recent{margin-top:10px}@media(max-width:800px){.columns{grid-template-columns:1fr}.trend-chart{height:260px}}
</style>
