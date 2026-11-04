<template>
  <div class="star-page">
    <div class="toolbar card">
      <div class="left">
        <el-input v-model="search" placeholder="搜记忆…" clearable size="default" class="search" />
        <el-checkbox v-model="includeArchived" @change="load">包含已忘记</el-checkbox>
      </div>
      <div class="right">
        <span class="stat">记忆 <b>{{ meta.total ?? 0 }}</b></span>
        <span class="stat fading">快忘了 <b>{{ meta.fading ?? 0 }}</b></span>
        <span class="stat pinned">钉住 <b>{{ meta.pinned ?? 0 }}</b></span>
        <el-button size="small" @click="resetView">重置视角</el-button>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="stage card">
      <canvas
        ref="canvas"
        @wheel.prevent="onWheel"
        @mousedown="onDown"
        @mousemove="onMove"
        @mouseup="onUp"
        @mouseleave="onUp"
        @click="onClick"
      />
      <div class="legend">
        <div
          v-for="l in layers"
          :key="l.type"
          class="legend-item"
          :class="{ off: hidden.has(l.type) }"
          @click="toggleLayer(l.type)"
        >
          <i :style="{ background: l.color }" />
          <span>{{ l.label }}</span>
          <em>{{ countOf(l.type) }}</em>
        </div>
      </div>
      <div v-if="empty" class="empty-tip">
        <p>还没有记忆</p>
        <span>聊几句，星海就会亮起来</span>
      </div>
      <div class="hint">滚轮缩放 · 拖空白处平移 · 点星星看详情</div>

      <transition name="slide">
        <aside v-if="selected" class="detail" :style="{ borderColor: colorOf(selected.type) }">
          <header>
            <i :style="{ background: colorOf(selected.type) }" />
            <span>{{ typeLabel(selected.type) }}</span>
            <el-button text size="small" class="close" @click="selected = null">✕</el-button>
          </header>
          <h3>{{ selected.key || '（无主题）' }}</h3>
          <p class="value">{{ selected.value }}</p>
          <div class="strength">
            <div class="bar"><i :style="{ width: (selected.strength * 100).toFixed(0) + '%', background: colorOf(selected.type) }" /></div>
            <span>记忆强度 {{ (selected.strength * 100).toFixed(0) }}%</span>
          </div>
          <dl>
            <dt>重要度</dt><dd>{{ selected.importance.toFixed(2) }}</dd>
            <dt>被想起</dt><dd>{{ selected.recallCount }} 次</dd>
            <dt>最近确认</dt><dd>{{ selected.lastConfirmed || '—' }}</dd>
            <dt v-if="selected.recurMd">每年</dt><dd v-if="selected.recurMd">{{ selected.recurMd }}</dd>
          </dl>
          <el-button
            size="small"
            :type="selected.pinned ? 'warning' : 'default'"
            @click="togglePin(selected)"
          >{{ selected.pinned ? '取消钉住' : '钉住，永不忘记' }}</el-button>
        </aside>
      </transition>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'MemoryStarMap' })
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '@/api/client'

interface GraphNode {
  id: string
  type: string
  subject: string
  key: string
  value: string
  importance: number
  strength: number
  pinned: boolean
  status: string
  fading: boolean
  recallCount: number
  lastConfirmed?: string | null
  recurMd?: string | null
}
interface GraphEdge { a: string; b: string; w: number; kind: string }
interface GraphLayer { type: string; label: string; color: string; ring: number }
interface GraphResp {
  nodes: GraphNode[]
  edges: GraphEdge[]
  layers: GraphLayer[]
  meta: { total: number; fading: number; pinned: number }
}

const canvas = ref<HTMLCanvasElement | null>(null)
const search = ref('')
const includeArchived = ref(false)
const loading = ref(false)
const selected = ref<GraphNode | null>(null)
const hidden = ref<Set<string>>(new Set())
const layers = ref<GraphLayer[]>([
  { type: 'relation', label: '你们之间', color: '#ff8fb8', ring: 1.0 },
  { type: 'profile', label: '关于对方', color: '#7ee8fa', ring: 1.7 },
  { type: 'event', label: '最近发生', color: '#9dffc9', ring: 2.4 },
  { type: 'world', label: '设定', color: '#c9a7ff', ring: 3.1 }
])
const meta = ref<{ total: number; fading: number; pinned: number }>({ total: 0, fading: 0, pinned: 0 })

const nodes = ref<GraphNode[]>([])
const edges = ref<GraphEdge[]>([])
const positions = new Map<string, { x: number; y: number }>()

const view = { scale: 1, tx: 0, ty: 0 }
let dragging = false
let moved = 0
let lastX = 0
let lastY = 0
let raf = 0
let dpr = 1
let audioStars: { x: number; y: number; r: number; a: number; p: number }[] = []

const empty = computed(() => nodes.value.length === 0)
const colorOf = (type: string) => layers.value.find(l => l.type === type)?.color ?? '#9aa4b5'
const typeLabel = (type: string) => layers.value.find(l => l.type === type)?.label ?? type
function countOf(type: string) {
  return nodes.value.filter(n => n.type === type).length
}

function hash(s: string) {
  let h = 2166136261
  for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619) }
  return ((h >>> 0) % 10000) / 10000
}

/** 布局：每条记忆落在自己那层的同心环上，角度按顺序排开 + 哈希抖动 */
function layout() {
  positions.clear()
  const groups: Record<string, GraphNode[]> = {}
  for (const n of nodes.value) {
    ;(groups[n.type] ??= []).push(n)
  }
  for (const layer of layers.value) {
    const arr = groups[layer.type] ?? []
    arr.forEach((n, i) => {
      const jitter = (hash(n.id) - 0.5) * 0.5
      const a = (i / Math.max(1, arr.length)) * Math.PI * 2 + jitter
      const r = layer.ring * 120 + (hash(n.id + 'r') - 0.5) * 42
      positions.set(n.id, { x: Math.cos(a) * r, y: Math.sin(a) * r * 0.72 })
    })
  }
}

function visible(n: GraphNode) {
  if (hidden.value.has(n.type)) return false
  const q = search.value.trim().toLowerCase()
  if (!q) return true
  return `${n.key} ${n.value}`.toLowerCase().includes(q)
}

function project(p: { x: number; y: number }, w: number, h: number) {
  return {
    x: w / 2 + (p.x + view.tx) * view.scale,
    y: h / 2 + (p.y + view.ty) * view.scale
  }
}

function resize() {
  const cv = canvas.value
  if (!cv) return
  dpr = window.devicePixelRatio || 1
  const rect = cv.parentElement!.getBoundingClientRect()
  cv.width = rect.width * dpr
  cv.height = rect.height * dpr
  cv.style.width = `${rect.width}px`
  cv.style.height = `${rect.height}px`
  audioStars = Array.from({ length: 220 }, () => ({
    x: Math.random(), y: Math.random(), r: Math.random() * 0.9 + 0.2,
    a: Math.random() * 0.5 + 0.08, p: Math.random() * 6.28
  }))
}

function draw() {
  const cv = canvas.value
  if (!cv) return
  const ctx = cv.getContext('2d')!
  const w = cv.width / dpr
  const h = cv.height / dpr
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)

  const bg = ctx.createRadialGradient(w / 2, h / 2, 60, w / 2, h / 2, Math.max(w, h) * 0.75)
  bg.addColorStop(0, '#131a35')
  bg.addColorStop(1, '#05070f')
  ctx.fillStyle = bg
  ctx.fillRect(0, 0, w, h)

  const t = Date.now() / 1000
  for (const s of audioStars) {
    ctx.globalAlpha = s.a * (0.6 + 0.4 * Math.sin(t * 1.2 + s.p))
    ctx.fillStyle = '#cdd8ff'
    ctx.beginPath()
    ctx.arc(s.x * w, s.y * h, s.r, 0, Math.PI * 2)
    ctx.fill()
  }
  ctx.globalAlpha = 1

  // 层环
  for (const l of layers.value) {
    if (hidden.value.has(l.type)) continue
    const c = project({ x: 0, y: 0 }, w, h)
    ctx.strokeStyle = hexA(l.color, 0.16)
    ctx.setLineDash([4, 8])
    ctx.beginPath()
    ctx.ellipse(c.x, c.y, l.ring * 120 * view.scale, l.ring * 120 * 0.72 * view.scale, 0, 0, Math.PI * 2)
    ctx.stroke()
    ctx.setLineDash([])
  }

  // 边
  for (const e of edges.value) {
    const a = nodes.value.find(n => n.id === e.a)
    const b = nodes.value.find(n => n.id === e.b)
    if (!a || !b || !visible(a) || !visible(b)) continue
    const pa = positions.get(e.a)
    const pb = positions.get(e.b)
    if (!pa || !pb) continue
    const A = project(pa, w, h)
    const B = project(pb, w, h)
    const strength = Math.min(a.strength, b.strength)
    ctx.strokeStyle = hexA(colorOf(a.type), 0.05 + 0.16 * e.w * strength)
    ctx.lineWidth = 0.6
    ctx.beginPath()
    ctx.moveTo(A.x, A.y)
    ctx.lineTo(B.x, B.y)
    ctx.stroke()
  }

  // 点：强度 → 亮度 + 尺寸；快忘了的发灰；钉住的金边
  const drawNodes = nodes.value.filter(visible).sort((x, y) => x.strength - y.strength)
  for (const n of drawNodes) {
    const p = positions.get(n.id)
    if (!p) continue
    const { x, y } = project(p, w, h)
    const s = Math.max(0.03, n.strength)
    const r = (2.2 + n.importance * 2.6) * view.scale * (0.55 + s * 0.75)
    const color = n.status !== 'active' ? '#5b6472' : colorOf(n.type)

    const glow = ctx.createRadialGradient(x, y, 0, x, y, r * 4.5)
    glow.addColorStop(0, hexA(color, 0.55 * s))
    glow.addColorStop(0.4, hexA(color, 0.18 * s))
    glow.addColorStop(1, hexA(color, 0))
    ctx.fillStyle = glow
    ctx.beginPath()
    ctx.arc(x, y, r * 4.5, 0, Math.PI * 2)
    ctx.fill()

    ctx.fillStyle = hexA(color, 0.25 + 0.75 * s)
    ctx.beginPath()
    ctx.arc(x, y, r, 0, Math.PI * 2)
    ctx.fill()

    if (n.pinned) {
      ctx.strokeStyle = 'rgba(255, 214, 102, 0.9)'
      ctx.lineWidth = 1.2
      ctx.beginPath()
      ctx.arc(x, y, r + 3, 0, Math.PI * 2)
      ctx.stroke()
    }
    if (selected.value?.id === n.id) {
      ctx.strokeStyle = '#ffffff'
      ctx.lineWidth = 1.4
      ctx.beginPath()
      ctx.arc(x, y, r + 6, 0, Math.PI * 2)
      ctx.stroke()
    }
  }

  raf = requestAnimationFrame(draw)
}

function hitTest(clientX: number, clientY: number): GraphNode | null {
  const cv = canvas.value
  if (!cv) return null
  const rect = cv.getBoundingClientRect()
  const w = rect.width
  const h = rect.height
  const mx = clientX - rect.left
  const my = clientY - rect.top
  let best: GraphNode | null = null
  let bestD = 18
  for (const n of nodes.value.filter(visible)) {
    const p = positions.get(n.id)
    if (!p) continue
    const { x, y } = project(p, w, h)
    const d = Math.hypot(x - mx, y - my)
    if (d < bestD) { bestD = d; best = n }
  }
  return best
}

function onWheel(e: WheelEvent) {
  const factor = e.deltaY < 0 ? 1.12 : 1 / 1.12
  view.scale = Math.min(3.2, Math.max(0.35, view.scale * factor))
}
function onDown(e: MouseEvent) {
  dragging = true
  moved = 0
  lastX = e.clientX
  lastY = e.clientY
}
function onMove(e: MouseEvent) {
  if (!dragging) return
  const dx = e.clientX - lastX
  const dy = e.clientY - lastY
  lastX = e.clientX
  lastY = e.clientY
  moved += Math.abs(dx) + Math.abs(dy)
  if (moved > 4) {
    view.tx += dx / view.scale
    view.ty += dy / view.scale
  }
}
function onUp() { dragging = false }
function onClick(e: MouseEvent) {
  if (moved > 4) return
  const hit = hitTest(e.clientX, e.clientY)
  if (hit) selected.value = hit
}
function resetView() {
  view.scale = 1
  view.tx = 0
  view.ty = 0
}
function toggleLayer(type: string) {
  const next = new Set(hidden.value)
  if (next.has(type)) next.delete(type)
  else next.add(type)
  hidden.value = next
}

async function togglePin(n: GraphNode) {
  try {
    await api(`/memories/${n.id}/pin`, { method: 'POST', body: { pinned: !n.pinned } })
    n.pinned = !n.pinned
    if (n.pinned) n.strength = 1
    ElMessage.success(n.pinned ? '已钉住，这条不会再忘' : '已取消钉住')
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

async function load() {
  loading.value = true
  try {
    const data = await api<GraphResp>(`/memories/graph?includeArchived=${includeArchived.value}`)
    nodes.value = data.nodes ?? []
    edges.value = data.edges ?? []
    layers.value = data.layers?.length ? data.layers : layers.value
    meta.value = { total: data.meta?.total ?? 0, fading: data.meta?.fading ?? 0, pinned: data.meta?.pinned ?? 0 }
    if (selected.value) {
      selected.value = nodes.value.find(n => n.id === selected.value!.id) ?? null
    }
    layout()
  } catch (e) {
    nodes.value = []
    edges.value = []
    ElMessage.error('记忆星图加载失败')
  } finally {
    loading.value = false
  }
}

function hexA(hex: string, a: number) {
  const n = parseInt(hex.slice(1), 16)
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${a})`
}

onMounted(() => {
  resize()
  load()
  draw()
  window.addEventListener('resize', resize)
})
onBeforeUnmount(() => {
  cancelAnimationFrame(raf)
  window.removeEventListener('resize', resize)
})
watch(search, () => { /* 绘制循环会读到最新值 */ })
</script>

<style scoped>
.star-page { display: flex; flex-direction: column; gap: 12px; height: calc(100vh - 120px); }
.toolbar { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; padding: 10px 14px; }
.toolbar .left { display: flex; align-items: center; gap: 14px; }
.search { width: 220px; }
.stat { color: #8b98ab; font-size: 13px; margin-right: 6px; }
.stat b { color: #e6edf7; }
.stat.fading b { color: #f0b45a; }
.stat.pinned b { color: #ffd166; }
.stage { position: relative; flex: 1; overflow: hidden; padding: 0; background: #05070f; min-height: 420px; }
.stage canvas { display: block; width: 100%; height: 100%; cursor: grab; }
.stage canvas:active { cursor: grabbing; }
.legend { position: absolute; left: 16px; bottom: 16px; display: flex; flex-direction: column; gap: 6px; font-size: 12px; }
.legend-item { display: flex; align-items: center; gap: 8px; color: #9fb0c6; cursor: pointer; user-select: none; }
.legend-item.off { opacity: 0.32; text-decoration: line-through; }
.legend-item i { width: 8px; height: 8px; border-radius: 50%; display: inline-block; }
.legend-item em { font-style: normal; color: #5d7189; }
.hint { position: absolute; right: 16px; bottom: 14px; color: #46586d; font-size: 12px; }
.empty-tip { position: absolute; inset: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; color: #5d7189; pointer-events: none; }
.empty-tip p { font-size: 16px; color: #93a3b8; margin: 0 0 6px; }
.detail { position: absolute; top: 14px; right: 14px; width: 280px; max-height: calc(100% - 28px); overflow: auto; background: rgba(10, 18, 28, 0.94); border: 1px solid #1b2c40; border-radius: 12px; padding: 14px; color: #cfe0f5; backdrop-filter: blur(6px); }
.detail header { display: flex; align-items: center; gap: 8px; font-size: 12px; color: #8b98ab; }
.detail header i { width: 8px; height: 8px; border-radius: 50%; }
.detail h3 { font-size: 15px; margin: 10px 0 6px; color: #eaf1fb; }
.detail .value { font-size: 13px; line-height: 1.7; color: #b9c8db; margin: 0 0 12px; white-space: pre-wrap; }
.detail .close { margin-left: auto; }
.strength { margin-bottom: 12px; }
.strength .bar { height: 4px; background: #16202e; border-radius: 4px; overflow: hidden; margin-bottom: 6px; }
.strength .bar i { display: block; height: 100%; border-radius: 4px; }
.strength span { font-size: 12px; color: #8b98ab; }
.detail dl { display: grid; grid-template-columns: 70px 1fr; gap: 6px 10px; font-size: 12px; margin: 0 0 12px; }
.detail dt { color: #5d7189; }
.detail dd { margin: 0; color: #b9c8db; }
.slide-enter-active, .slide-leave-active { transition: all 0.18s ease; }
.slide-enter-from, .slide-leave-to { opacity: 0; transform: translateX(12px); }
</style>
