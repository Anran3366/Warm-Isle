<template>
  <div class="dashboard">
    <div v-if="loading" class="skeleton-grid">
      <el-skeleton v-for="i in 5" :key="i" class="card" :rows="2" animated />
    </div>

    <template v-else-if="!error">
      <div class="stat-grid">
        <div class="card stat-card">
          <div class="stat-label">机器人状态</div>
          <div class="stat-value">
            <el-tag :type="status?.bot.online ? 'success' : 'info'" effect="plain" round>
              {{ status?.bot.online ? '在线' : '离线' }}
            </el-tag>
          </div>
          <div class="stat-sub">运行 {{ formatUptime(status?.bot.uptimeSec ?? 0) }}</div>
        </div>

        <div class="card stat-card">
          <div class="stat-label">当前人设</div>
          <div class="stat-value accent">{{ status?.persona?.name ?? '—' }}</div>
          <div class="stat-sub">{{ status?.persona ? '已激活' : '未设置' }}</div>
        </div>

        <div class="card stat-card">
          <div class="stat-label">今日消息</div>
          <div class="stat-value num">{{ messagesCount.value }}</div>
          <div class="stat-sub">条对话</div>
        </div>

        <div class="card stat-card">
          <div class="stat-label">今日花费</div>
          <div class="stat-value num accent">¥{{ costCount.value }}</div>
          <div class="stat-sub num">{{ tokensCount.value }} tokens</div>
        </div>

        <div class="card stat-card">
          <div class="stat-label">记忆库</div>
          <div class="stat-value num">{{ factsCount.value }}</div>
          <div class="stat-sub">
            {{ status?.memory.pending ? `${status.memory.pending} 条待确认` : '无待确认' }}
          </div>
        </div>
      </div>

      <div class="card chart-card">
        <div class="chart-header">
          <h3 class="chart-title">近 7 天趋势</h3>
          <el-radio-group v-model="chartMode" size="small">
            <el-radio-button value="cost">花费</el-radio-button>
            <el-radio-button value="tokens">Token</el-radio-button>
          </el-radio-group>
        </div>
        <div ref="chartRef" class="chart-body" />
      </div>
    </template>

    <div v-else class="card error-card">
      <el-icon :size="40" color="var(--c-danger)"><WarningFilled /></el-icon>
      <p>加载失败：{{ error }}</p>
      <el-button type="primary" @click="loadData">重试</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'DashboardView' })
import { ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import * as echarts from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, LegendComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { WarningFilled } from '@element-plus/icons-vue'
import { api } from '@/api/client'
import type { StatusResp, UsagePoint } from '@/api/types'
import { useCountUp } from '@/utils/format'

echarts.use([LineChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])

const status = ref<StatusResp | null>(null)
const usage = ref<UsagePoint[]>([])
const loading = ref(true)
const error = ref('')
const chartRef = ref<HTMLElement | null>(null)
const chartMode = ref<'cost' | 'tokens'>('cost')
let chart: echarts.ECharts | null = null

const messagesCount = useCountUp(0, 600, 0)
const costCount = useCountUp(0, 600, 2)
const tokensCount = useCountUp(0, 600, 0)
const factsCount = useCountUp(0, 600, 0)

function formatUptime(sec: number): string {
  const d = Math.floor(sec / 86400)
  const h = Math.floor((sec % 86400) / 3600)
  if (d > 0) return `${d} 天 ${h} 小时`
  const m = Math.floor((sec % 3600) / 60)
  return `${h} 小时 ${m} 分`
}

async function loadData() {
  loading.value = true
  error.value = ''
  try {
    const [s, u] = await Promise.all([
      api<StatusResp>('/status'),
      api<UsagePoint[]>('/usage?from=&to=')
    ])
    status.value = s
    usage.value = u
    // Set countUp targets
    messagesCount.target = s.today.messages
    costCount.target = s.today.cost
    tokensCount.target = s.today.tokens
    factsCount.target = s.memory.facts
    await nextTick()
    renderChart()
    // Trigger number animations
    messagesCount.start()
    costCount.start()
    tokensCount.start()
    factsCount.start()
  } catch (e: any) {
    error.value = e?.message ?? '未知错误'
  } finally {
    loading.value = false
  }
}

function getChartColors() {
  const isDark = document.documentElement.getAttribute('data-theme') === 'dark'
  return {
    tooltipBg: isDark ? 'rgba(37,34,32,0.96)' : 'rgba(255,255,255,0.96)',
    tooltipBorder: isDark ? '#3a3530' : '#e8e1d9',
    tooltipText: isDark ? '#e8e1d9' : '#2f2a25',
    axisLine: isDark ? '#3a3530' : '#e8e1d9',
    axisLabel: isDark ? '#9a9189' : '#7a7169',
    splitLine: isDark ? '#2a2520' : '#f0ebe5'
  }
}

function renderChart() {
  if (!chartRef.value || !usage.value.length) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
  }
  const colors = getChartColors()
  const dates = usage.value.map(u => u.date.slice(5))
  const isCost = chartMode.value === 'cost'
  chart.setOption({
    animationDuration: 800,
    animationEasing: 'cubicOut',
    tooltip: {
      trigger: 'axis',
      backgroundColor: colors.tooltipBg,
      borderColor: colors.tooltipBorder,
      textStyle: { color: colors.tooltipText, fontSize: 12 },
      formatter(params: any) {
        const p = params[0]
        return `${p.name}<br/>${isCost ? '花费' : 'Token'}：<b>${isCost ? '¥' + p.value.toFixed(2) : p.value.toLocaleString()}</b>`
      }
    },
    grid: { left: 48, right: 20, top: 16, bottom: 28 },
    xAxis: {
      type: 'category',
      data: dates,
      axisLine: { lineStyle: { color: colors.axisLine } },
      axisLabel: { color: colors.axisLabel, fontSize: 11 },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: colors.splitLine } },
      axisLabel: {
        color: colors.axisLabel,
        fontSize: 11,
        formatter: (v: number) => isCost ? `¥${v}` : v >= 1000 ? `${v / 1000}k` : String(v)
      }
    },
    series: [{
      type: 'line',
      data: usage.value.map(u => isCost ? u.cost : u.tokens),
      smooth: true,
      symbol: 'circle',
      symbolSize: 6,
      lineStyle: { color: '#e8927c', width: 2.5 },
      itemStyle: { color: '#e8927c' },
      areaStyle: {
        color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
          { offset: 0, color: 'rgba(232,146,124,0.18)' },
          { offset: 1, color: 'rgba(232,146,124,0.01)' }
        ])
      }
    }]
  })
}

watch(chartMode, () => renderChart())

function handleResize() {
  chart?.resize()
}

let themeObserver: MutationObserver | null = null

onMounted(() => {
  loadData()
  window.addEventListener('resize', handleResize)
  themeObserver = new MutationObserver(() => renderChart())
  themeObserver.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] })
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  themeObserver?.disconnect()
  chart?.dispose()
})
</script>

<style scoped>
.dashboard { display: flex; flex-direction: column; gap: 20px; }
.skeleton-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); gap: 16px; }
.stat-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); gap: 16px; }
.stat-card { display: flex; flex-direction: column; gap: 6px; }
.stat-label { font-size: 13px; color: var(--c-text-2); }
.stat-value { font-size: 26px; font-weight: 600; }
.stat-value.accent { color: var(--c-primary); }
.stat-sub { font-size: 12px; color: var(--c-text-2); }
.chart-card { padding: 20px; }
.chart-header { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.chart-title { margin: 0; font-size: 15px; font-weight: 600; }
.chart-body { height: 280px; }
.error-card { display: flex; flex-direction: column; align-items: center; gap: 12px; padding: 48px; color: var(--c-text-2); }

@media (max-width: 768px) {
  .stat-grid { grid-template-columns: 1fr 1fr; gap: 12px; }
  .stat-value { font-size: 22px; }
  .chart-body { height: 220px; }
}
@media (max-width: 480px) {
  .stat-grid { grid-template-columns: 1fr; }
}
</style>
