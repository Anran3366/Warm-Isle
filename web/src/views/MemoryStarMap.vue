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
        <el-button size="small" :type="autoRotate ? 'primary' : 'default'" @click="autoRotate = !autoRotate">
          {{ autoRotate ? '暂停自转' : '继续自转' }}
        </el-button>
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
        <span>聊几句，内核周围就会亮起来</span>
      </div>
      <div class="hint">拖动旋转 · 滚轮缩放 · 点星星看详情 · 越靠近内核 = 记得越牢</div>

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
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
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
interface GraphLayer { type: string; label: string; color: string; ring?: number }
interface GraphResp {
  nodes: GraphNode[]
  edges: GraphEdge[]
  layers: GraphLayer[]
  meta: { total: number; fading: number; pinned: number }
}

/** 内核半径 / 最远的记忆离内核多远（强度 0 → 最远） */
const CORE_R = 112
const MAX_ORBIT = 215
const CAMERA = 740
/** 内核表面的粒子数：太少像点阵，太多像毛球 */
const PARTICLE_COUNT = 900

const canvas = ref<HTMLCanvasElement | null>(null)
const search = ref('')
const includeArchived = ref(false)
const loading = ref(false)
const selected = ref<GraphNode | null>(null)
const hidden = ref<Set<string>>(new Set())
const autoRotate = ref(true)
const layers = ref<GraphLayer[]>([
  { type: 'relation', label: '你们之间', color: '#ff8fb8' },
  { type: 'profile', label: '关于对方', color: '#7ee8fa' },
  { type: 'event', label: '最近发生', color: '#9dffc9' },
  { type: 'world', label: '设定', color: '#c9a7ff' }
])
const meta = ref<{ total: number; fading: number; pinned: number }>({ total: 0, fading: 0, pinned: 0 })

const nodes = ref<GraphNode[]>([])
const edges = ref<GraphEdge[]>([])

interface Star extends GraphNode {
  ux: number
  uy: number
  uz: number
  dist: number
}

const stars = new Map<string, Star>()
const screenPos = new Map<string, { x: number; y: number; r: number; z: number }>()

/** 内核表面粒子：单位球上均匀撒点，带一点半径抖动，转起来像一层流动的壳 */
let shell: { x: number; y: number; z: number; phase: number; size: number }[] = []

let rotY = 0.3
let rotX = -0.3
let zoom = 1
let dragging = false
let moved = 0
let lastX = 0
let lastY = 0
let raf = 0
let dpr = 1
let W = 0
let H = 0
let dust: { x: number; y: number; r: number; a: number; p: number }[] = []

const empty = computed(() => nodes.value.length === 0)
const colorOf = (type: string) => layers.value.find(l => l.type === type)?.color ?? '#9aa4b5'
const typeLabel = (type: string) => layers.value.find(l => l.type === type)?.label ?? type
function countOf(type: string) {
  return nodes.value.filter(n => n.type === type).length
}

/**
 * 摆位：每条记忆按 Fibonacci 球取方向；离内核的距离 = 1 − strength。
 * 强度 1 → 贴着内核（9px），强度 0 → 飘到最外圈（215px）。
 */
function layout() {
  stars.clear()
  const list = nodes.value
  const n = Math.max(1, list.length)
  const golden = Math.PI * (3 - Math.sqrt(5))
  list.forEach((node, i) => {
    const y = 1 - ((i + 0.5) * 2) / n
    const r = Math.sqrt(Math.max(0, 1 - y * y))
    const phi = i * golden
    const s = Math.max(0, Math.min(1, node.strength))
    const dist = 9 + Math.pow(1 - s, 1.35) * MAX_ORBIT
    stars.set(node.id, {
      ...node,
      ux: Math.cos(phi) * r,
      uy: y,
      uz: Math.sin(phi) * r,
      dist
    })
  })
}

function buildShell() {
  shell = []
  const golden = Math.PI * (3 - Math.sqrt(5))
  for (let i = 0; i < PARTICLE_COUNT; i++) {
    const y = 1 - (i / (PARTICLE_COUNT - 1)) * 2
    const r = Math.sqrt(Math.max(0, 1 - y * y))
    const phi = i * golden
    shell.push({
      x: Math.cos(phi) * r,
      y,
      z: Math.sin(phi) * r,
      phase: Math.random() * Math.PI * 2,
      size: 0.55 + Math.random() * 0.9
    })
  }
}

function visible(n: GraphNode) {
  if (hidden.value.has(n.type)) return false
  const q = search.value.trim().toLowerCase()
  if (!q) return true
  return `${n.key} ${n.value}`.toLowerCase().includes(q)
}

function rot(x: number, y: number, z: number) {
  const cy = Math.cos(rotY), sy = Math.sin(rotY)
  const x1 = x * cy + z * sy
  const z1 = -x * sy + z * cy
  const cx = Math.cos(rotX), sx = Math.sin(rotX)
  const y1 = y * cx - z1 * sx
  const z2 = y * sx + z1 * cx
  return { x: x1, y: y1, z: z2 }
}

function fitScale() {
  return Math.min(1, (Math.min(W, H) / 2 - 40) / (CORE_R + MAX_ORBIT))
}

function project(p: { x: number; y: number; z: number }, cx: number, cy: number) {
  const s = (CAMERA / (CAMERA + p.z)) * zoom * fitScale()
  return { x: cx + p.x * s, y: cy + p.y * s, z: p.z, s }
}

function resize() {
  const cv = canvas.value
  if (!cv) return
  dpr = window.devicePixelRatio || 1
  const rect = cv.parentElement!.getBoundingClientRect()
  W = rect.width
  H = rect.height
  cv.width = W * dpr
  cv.height = H * dpr
  cv.style.width = `${W}px`
  cv.style.height = `${H}px`
  dust = Array.from({ length: 300 }, () => ({
    x: Math.random(), y: Math.random(), r: Math.random() * 1 + 0.2,
    a: Math.random() * 0.5 + 0.05, p: Math.random() * 6.28
  }))
}

function hexA(hex: string, a: number) {
  const v = parseInt(hex.slice(1), 16)
  return `rgba(${(v >> 16) & 255},${(v >> 8) & 255},${v & 255},${a})`
}

function draw() {
  const cv = canvas.value
  if (!cv) return
  const ctx = cv.getContext('2d')!
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)

  const cx = W / 2
  const cy = H / 2
  const t = Date.now() / 1000

  if (autoRotate.value && !dragging) rotY += 0.0024

  const bg = ctx.createRadialGradient(cx, cy, 60, cx, cy, Math.max(W, H) * 0.7)
  bg.addColorStop(0, '#0a1226')
  bg.addColorStop(1, '#03050b')
  ctx.fillStyle = bg
  ctx.fillRect(0, 0, W, H)

  for (const d of dust) {
    ctx.globalAlpha = d.a * (0.55 + 0.45 * Math.sin(t * 1.2 + d.p))
    ctx.fillStyle = '#cdd8ff'
    ctx.beginPath()
    ctx.arc(d.x * W, d.y * H, d.r, 0, Math.PI * 2)
    ctx.fill()
  }
  ctx.globalAlpha = 1

  drawHud(ctx, cx, cy, t)
  drawShell(ctx, cx, cy, t)
  drawArcs(ctx, cx, cy, t)
  drawNodes(ctx, cx, cy, t)

  raf = requestAnimationFrame(draw)
}

/** 机械 HUD：外圈刻度、四角括号、状态文字 */
function drawHud(ctx: CanvasRenderingContext2D, cx: number, cy: number, t: number) {
  const ringR = CORE_R * zoom * fitScale() * 1.42
  ctx.save()
  ctx.translate(cx, cy)
  ctx.rotate(t * 0.05)
  for (let i = 0; i < 96; i++) {
    const a = (i / 96) * Math.PI * 2
    const long = i % 8 === 0
    const r1 = ringR
    const r2 = ringR + (long ? 9 : 4)
    ctx.strokeStyle = long ? 'rgba(126, 232, 250, 0.42)' : 'rgba(126, 232, 250, 0.16)'
    ctx.lineWidth = long ? 1.2 : 0.8
    ctx.beginPath()
    ctx.moveTo(Math.cos(a) * r1, Math.sin(a) * r1)
    ctx.lineTo(Math.cos(a) * r2, Math.sin(a) * r2)
    ctx.stroke()
  }
  ctx.restore()

  const pad = 18
  const len = 26
  ctx.strokeStyle = 'rgba(126, 232, 250, 0.28)'
  ctx.lineWidth = 1.2
  const corners = [
    [pad, pad, 1, 1], [W - pad, pad, -1, 1],
    [pad, H - pad, 1, -1], [W - pad, H - pad, -1, -1]
  ]
  for (const [x, y, sx, sy] of corners) {
    ctx.beginPath()
    ctx.moveTo(x + sx * len, y)
    ctx.lineTo(x, y)
    ctx.lineTo(x, y + sy * len)
    ctx.stroke()
  }

  ctx.font = '11px ui-monospace, SFMono-Regular, Menlo, monospace'
  ctx.textBaseline = 'top'
  ctx.fillStyle = 'rgba(126, 232, 250, 0.55)'
  ctx.fillText('MEMORY CORE', pad + 10, pad + 12)
  ctx.fillStyle = 'rgba(160, 190, 220, 0.45)'
  ctx.fillText(`NODES ${String(meta.value.total).padStart(3, '0')}`, pad + 10, pad + 30)
  const avg = nodes.value.length
    ? nodes.value.reduce((s, n) => s + n.strength, 0) / nodes.value.length
    : 0
  ctx.fillText(`SYNC ${(avg * 100).toFixed(1)}%`, pad + 10, pad + 46)
  ctx.fillText(`ROT ${(((rotY * 180) / Math.PI) % 360).toFixed(1)}°`, pad + 10, pad + 62)
}

/** 内核：背面粒子 → 球体 → 正面粒子 → 扫描环 */
function drawShell(ctx: CanvasRenderingContext2D, cx: number, cy: number, t: number) {
  const R = CORE_R
  const back: { x: number; y: number; s: number; a: number }[] = []
  const front: { x: number; y: number; s: number; a: number }[] = []

  for (const p of shell) {
    const wobble = 1 + Math.sin(t * 0.9 + p.phase) * 0.012
    const q = rot(p.x * R * wobble, p.y * R * wobble, p.z * R * wobble)
    const pr = project(q, cx, cy)
    const depth = q.z / R
    const twinkle = 0.7 + 0.3 * Math.sin(t * 2.1 + p.phase)
    const alpha = (depth > 0 ? 0.12 : 0.55) * twinkle * (1 - Math.abs(depth) * 0.25)
    const size = p.size * pr.s * (depth > 0 ? 0.85 : 1)
    ;(depth > 0 ? back : front).push({ x: pr.x, y: pr.y, s: size, a: alpha })
  }

  for (const p of back) {
    ctx.fillStyle = `rgba(96, 170, 220, ${Math.max(0, p.a)})`
    ctx.beginPath()
    ctx.arc(p.x, p.y, p.s, 0, Math.PI * 2)
    ctx.fill()
  }

  const sphereR = R * zoom * fitScale() * 0.99
  const body = ctx.createRadialGradient(cx - sphereR * 0.32, cy - sphereR * 0.36, sphereR * 0.05, cx, cy, sphereR)
  body.addColorStop(0, 'rgba(22, 52, 84, 0.96)')
  body.addColorStop(0.6, 'rgba(10, 24, 42, 0.97)')
  body.addColorStop(1, 'rgba(5, 10, 18, 0.98)')
  ctx.fillStyle = body
  ctx.beginPath()
  ctx.arc(cx, cy, sphereR, 0, Math.PI * 2)
  ctx.fill()

  ctx.strokeStyle = 'rgba(126, 232, 250, 0.5)'
  ctx.lineWidth = 1.2
  ctx.stroke()

  const rim = ctx.createRadialGradient(cx, cy, sphereR * 0.86, cx, cy, sphereR * 1.22)
  rim.addColorStop(0, 'rgba(96, 165, 250, 0)')
  rim.addColorStop(0.45, 'rgba(96, 165, 250, 0.12)')
  rim.addColorStop(1, 'rgba(96, 165, 250, 0)')
  ctx.fillStyle = rim
  ctx.beginPath()
  ctx.arc(cx, cy, sphereR * 1.22, 0, Math.PI * 2)
  ctx.fill()

  for (const p of front) {
    ctx.fillStyle = `rgba(170, 235, 255, ${Math.max(0, p.a)})`
    ctx.beginPath()
    ctx.arc(p.x, p.y, p.s, 0, Math.PI * 2)
    ctx.fill()
  }

  // 扫描环：绕赤道转的一圈光，只画前半圈
  const scanStart = t * 0.35
  let prev: { x: number; y: number; z: number } | null = null
  for (let i = 0; i <= 180; i++) {
    const a = scanStart + (i / 180) * Math.PI * 2
    const q = rot(Math.cos(a) * R * 1.01, 0, Math.sin(a) * R * 1.01)
    const pr = project(q, cx, cy)
    if (prev && q.z < 0 && prev.z < 0) {
      ctx.strokeStyle = `rgba(126, 232, 250, ${0.05 + 0.22 * (i / 180)})`
      ctx.lineWidth = 1.4
      ctx.beginPath()
      ctx.moveTo(prev.x, prev.y)
      ctx.lineTo(pr.x, pr.y)
      ctx.stroke()
    }
    prev = { x: pr.x, y: pr.y, z: q.z }
  }
}

/** 记忆连线：从内核表面弧出去，越远的越淡；强度高的带流动光点 */
function drawArcs(ctx: CanvasRenderingContext2D, cx: number, cy: number, t: number) {
  const list: { star: Star; p: { x: number; y: number; z: number }; a: { x: number; y: number; z: number } }[] = []
  for (const star of stars.values()) {
    if (!visible(star)) continue
    const orbit = CORE_R + star.dist
    list.push({
      star,
      p: rot(star.ux * orbit, star.uy * orbit, star.uz * orbit),
      a: rot(star.ux * CORE_R, star.uy * CORE_R, star.uz * CORE_R)
    })
  }
  list.sort((m, n) => n.p.z - m.p.z)

  for (const item of list) {
    const { star } = item
    const P = project(item.p, cx, cy)
    const A = project(item.a, cx, cy)
    const back = item.p.z > 0
    const s = Math.max(0.04, star.strength)
    const color = star.status !== 'active' ? '#5b6472' : colorOf(star.type)

    const mx = (A.x + P.x) / 2
    const my = (A.y + P.y) / 2
    const ox = mx - cx
    const oy = my - cy
    const olen = Math.hypot(ox, oy) || 1
    const bulge = Math.min(46, Math.hypot(P.x - A.x, P.y - A.y) * 0.22)
    const cxp = mx + (ox / olen) * bulge
    const cyp = my + (oy / olen) * bulge

    ctx.strokeStyle = hexA(color, (back ? 0.07 : 0.24) * (0.2 + 0.8 * s))
    ctx.lineWidth = Math.max(0.5, 0.9 * P.s)
    ctx.beginPath()
    ctx.moveTo(A.x, A.y)
    ctx.quadraticCurveTo(cxp, cyp, P.x, P.y)
    ctx.stroke()

    if (!back && star.strength > 0.55) {
      const u = (t * 0.35 + (star.id.charCodeAt(0) % 10) / 10) % 1
      const v = 1 - u
      const px = v * v * A.x + 2 * v * u * cxp + u * u * P.x
      const py = v * v * A.y + 2 * v * u * cyp + u * u * P.y
      ctx.fillStyle = hexA(color, 0.85)
      ctx.beginPath()
      ctx.arc(px, py, 1.6 * P.s, 0, Math.PI * 2)
      ctx.fill()
    }
  }
}

function drawNodes(ctx: CanvasRenderingContext2D, cx: number, cy: number, t: number) {
  screenPos.clear()
  for (const star of stars.values()) {
    if (!visible(star)) continue
    const orbit = CORE_R + star.dist
    const q = rot(star.ux * orbit, star.uy * orbit, star.uz * orbit)
    const P = project(q, cx, cy)
    const A = project(rot(star.ux * CORE_R, star.uy * CORE_R, star.uz * CORE_R), cx, cy)
    const back = q.z > 0
    const s = Math.max(0.04, star.strength)
    const color = star.status !== 'active' ? '#5b6472' : colorOf(star.type)

    ctx.fillStyle = hexA(color, back ? 0.16 : 0.5)
    ctx.beginPath()
    ctx.arc(A.x, A.y, Math.max(0.7, 1.4 * P.s), 0, Math.PI * 2)
    ctx.fill()

    const r = (2 + star.importance * 2.2) * P.s * (0.6 + 0.6 * s)
    const halo = ctx.createRadialGradient(P.x, P.y, 0, P.x, P.y, r * 5)
    halo.addColorStop(0, hexA(color, (back ? 0.2 : 0.62) * s))
    halo.addColorStop(0.35, hexA(color, (back ? 0.06 : 0.18) * s))
    halo.addColorStop(1, hexA(color, 0))
    ctx.fillStyle = halo
    ctx.beginPath()
    ctx.arc(P.x, P.y, r * 5, 0, Math.PI * 2)
    ctx.fill()

    ctx.fillStyle = hexA(color, (back ? 0.28 : 0.5) + 0.5 * s)
    ctx.beginPath()
    ctx.arc(P.x, P.y, r, 0, Math.PI * 2)
    ctx.fill()

    if (star.pinned) {
      const pr = r + 3 + Math.sin(t * 3) * 1.2
      ctx.strokeStyle = 'rgba(255, 214, 102, 0.85)'
      ctx.lineWidth = 1.2
      ctx.beginPath()
      ctx.arc(P.x, P.y, pr, 0, Math.PI * 2)
      ctx.stroke()
    }
    if (selected.value?.id === star.id) {
      ctx.strokeStyle = '#ffffff'
      ctx.lineWidth = 1.4
      ctx.beginPath()
      ctx.arc(P.x, P.y, r + 6, 0, Math.PI * 2)
      ctx.stroke()
    }

    screenPos.set(star.id, { x: P.x, y: P.y, r: Math.max(6, r + 4), z: q.z })
  }
}

function hitTest(clientX: number, clientY: number): GraphNode | null {
  const cv = canvas.value
  if (!cv) return null
  const rect = cv.getBoundingClientRect()
  const mx = clientX - rect.left
  const my = clientY - rect.top
  let best: GraphNode | null = null
  let bestD = 16
  for (const [id, p] of screenPos) {
    const d = Math.hypot(p.x - mx, p.y - my)
    if (d < Math.max(bestD, p.r)) {
      bestD = d
      best = stars.get(id) ?? null
    }
  }
  return best
}

function onWheel(e: WheelEvent) {
  zoom = Math.min(2.6, Math.max(0.45, zoom * (e.deltaY < 0 ? 1.1 : 1 / 1.1)))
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
  rotY += dx * 0.006
  rotX = Math.max(-1.2, Math.min(1.2, rotX + dy * 0.005))
}
function onUp() { dragging = false }
function onClick(e: MouseEvent) {
  if (moved > 4) return
  const hit = hitTest(e.clientX, e.clientY)
  if (hit) selected.value = hit
}
function resetView() {
  zoom = 1
  rotY = 0.3
  rotX = -0.3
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
    const s = stars.get(n.id)
    if (s) {
      s.pinned = n.pinned
      s.strength = n.strength
      s.dist = 9 + Math.pow(1 - n.strength, 1.35) * MAX_ORBIT
    }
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
    if (data.layers?.length) layers.value = data.layers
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

onMounted(() => {
  buildShell()
  resize()
  load()
  draw()
  window.addEventListener('resize', resize)
})
onBeforeUnmount(() => {
  cancelAnimationFrame(raf)
  window.removeEventListener('resize', resize)
})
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
.stage { position: relative; flex: 1; overflow: hidden; padding: 0; background: #03050b; min-height: 460px; }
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
