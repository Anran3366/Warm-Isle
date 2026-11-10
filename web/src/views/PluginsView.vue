<template>
  <div class="plugins-page">
    <section class="card hero">
      <div class="hero-main">
        <div class="hero-icon" aria-hidden="true">
          <el-icon :size="24"><Grid /></el-icon>
        </div>
        <div class="hero-text">
          <h2 class="hero-title">能力插件</h2>
          <p class="hero-desc">
            插件是「能力包」：装一次，所有账号按需启用。未启用时她什么都不会多，也不会多说一句话。
          </p>
        </div>
      </div>
      <div class="hero-control">
        <el-tag :type="pluginEnabled ? 'success' : 'info'" size="large">
          {{ pluginEnabled ? '插件链路已开启' : '插件链路未开启' }}
        </el-tag>
      </div>
    </section>

    <section class="card">
      <div class="card-head">
        <h3>已安装</h3>
        <div class="head-actions">
          <el-upload
            :show-file-list="false"
            accept=".zip"
            :http-request="onPickFile"
            :disabled="installing"
          >
            <el-button type="primary" :loading="installing">
              安装本地 zip
            </el-button>
          </el-upload>
          <el-button :loading="loading" @click="load">刷新</el-button>
        </div>
      </div>

      <el-empty v-if="!loading && installed.length === 0" description="还没有插件。先装一个「唱歌」试试。" />

      <el-table v-else v-loading="loading" :data="installed" row-key="id" class="plugin-table">
        <el-table-column label="插件" min-width="220">
          <template #default="{ row }">
            <div class="plugin-name">
              <el-button link type="primary" class="plugin-link" @click="openDetail(row)">{{ row.name }}</el-button>
              <el-tag size="small" effect="plain">{{ row.runtime }}</el-tag>
              <el-tag v-if="row.status !== 'installed'" size="small" type="danger">{{ row.status }}</el-tag>
            </div>
            <div class="plugin-desc">{{ row.description }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="version" label="版本" width="90" />
        <el-table-column label="意图" width="140">
          <template #default="{ row }">
            <code class="intent">{{ row.intent || '-' }}</code>
          </template>
        </el-table-column>
        <el-table-column label="启用账号" min-width="220">
          <template #default="{ row }">
            <div class="bot-switches">
              <span v-for="botId in bots" :key="botId" class="bot-switch">
                <el-switch
                  :model-value="row.enabledFor.includes(botId)"
                  size="small"
                  @change="(v: string | number | boolean) => toggle(row, botId, Boolean(v))"
                />
                <span class="bot-id">{{ botId }}</span>
              </span>
              <span v-if="bots.length === 0" class="muted">暂无账号</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="110" align="right">
          <template #default="{ row }">
            <el-button text type="danger" @click="uninstall(row)">卸载</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="card">
      <div class="card-head">
        <h3>最近运行</h3>
        <span class="muted">只记匿名运行信息，不含聊天内容与 QQ 号</span>
      </div>
      <el-empty v-if="runs.length === 0" description="还没有运行记录" />
      <el-table v-else :data="runs" size="small" max-height="320">
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column label="插件" min-width="180">
          <template #default="{ row }">{{ row.pluginId }} <span class="muted">v{{ row.version }}</span></template>
        </el-table-column>
        <el-table-column label="结果" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ok' ? 'success' : 'danger'" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="errorCode" label="错误码" width="150" />
        <el-table-column prop="latencyMs" label="耗时(ms)" width="100" />
      </el-table>
    </section>

    <el-dialog v-model="previewVisible" title="安装确认" width="520px">
      <div v-if="preview">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="插件">{{ preview.name }} <code>{{ preview.id }}</code></el-descriptions-item>
          <el-descriptions-item label="版本">{{ preview.version }}（{{ preview.runtime }}）</el-descriptions-item>
          <el-descriptions-item label="意图">{{ preview.intent || '-' }}</el-descriptions-item>
          <el-descriptions-item label="联网">
            {{ preview.outbound.length ? preview.outbound.join('、') : '不联网' }}
          </el-descriptions-item>
          <el-descriptions-item label="写记忆">
            {{ preview.memoryWrite === 'none' ? '不写' : '会写「我做过的事」，每天最多 5 条' }}
          </el-descriptions-item>
        </el-descriptions>
        <p class="preview-note">装完默认不启用，需要在上表里打开。</p>
      </div>
      <template #footer>
        <el-button @click="previewVisible = false">取消</el-button>
        <el-button type="primary" :loading="installing" @click="confirmInstall">确认安装</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" :title="detailTitle" size="600px" class="detail-drawer">
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail">
          <div class="detail-section">
            <h4>基本信息</h4>
            <el-descriptions :column="1" size="small" border>
              <el-descriptions-item label="标识"><code>{{ detail.id }}</code></el-descriptions-item>
              <el-descriptions-item label="版本">{{ detail.version }}</el-descriptions-item>
              <el-descriptions-item label="运行形态">{{ runtimeLabel }}</el-descriptions-item>
              <el-descriptions-item label="作者">{{ detail.manifest?.author?.name || '-' }}</el-descriptions-item>
              <el-descriptions-item label="许可">{{ detail.manifest?.license || '-' }}</el-descriptions-item>
              <el-descriptions-item label="来源">{{ detail.source === 'upload' ? '本地上传' : detail.source }}</el-descriptions-item>
              <el-descriptions-item label="给谁开了">{{ enabledText }}</el-descriptions-item>
            </el-descriptions>
          </div>

          <div class="detail-section">
            <h4>连接方式</h4>
            <el-descriptions :column="1" size="small" border>
              <el-descriptions-item label="类型">{{ connectionType }}</el-descriptions-item>
              <el-descriptions-item v-for="r in endpointRows" :key="r.label" :label="r.label">
                <code class="addr">{{ r.value }}</code>
              </el-descriptions-item>
              <el-descriptions-item label="联网白名单">
                {{ outbound.length ? outbound.join('、') : '不联网' }}
              </el-descriptions-item>
            </el-descriptions>
            <p v-if="!endpointRows.length" class="detail-note">
              数据型插件：素材（音频 / 图片 / 文本）全部在包里，运行时不连任何外部服务，也没有需要填写的地址。
            </p>
          </div>

          <div class="detail-section">
            <h4>怎么触发</h4>
            <el-descriptions :column="1" size="small" border>
              <el-descriptions-item label="意图">{{ detail.manifest?.intent?.id || '-' }}</el-descriptions-item>
              <el-descriptions-item label="会接这些话">
                <span class="example-chips">
                  <el-tag v-for="ex in examples" :key="ex" size="small" effect="plain">{{ ex }}</el-tag>
                  <span v-if="!examples.length" class="muted">-</span>
                </span>
              </el-descriptions-item>
            </el-descriptions>
            <div v-if="actions.length" class="action-list">
              <div v-for="a in actions" :key="a.name" class="action-item">
                <div class="action-head">
                  <code>{{ a.name }}</code>
                  <span class="muted">{{ (a.returns || ['text']).join(' + ') }}</span>
                  <span class="muted">超时 {{ a.timeoutMs || 15000 }}ms</span>
                </div>
                <div class="action-desc">{{ a.description }}</div>
                <div v-if="paramsOf(a).length" class="action-params">
                  <el-tag
                    v-for="p in paramsOf(a)"
                    :key="p.name"
                    size="small"
                    :type="p.required ? 'warning' : 'info'"
                    effect="plain"
                  >
                    {{ p.name }}{{ p.required ? '（必填）' : '（可选）' }}
                  </el-tag>
                </div>
              </div>
            </div>
          </div>

          <div v-if="catalogEntries.length" class="detail-section">
            <h4>能做什么（{{ catalogEntries.length }} 项）</h4>
            <el-table :data="catalogEntries" size="small" border>
              <el-table-column prop="value" label="名称" width="120" />
              <el-table-column label="也认这些叫法" min-width="150">
                <template #default="{ row }">{{ (row.aliases || []).join('、') || '-' }}</template>
              </el-table-column>
              <el-table-column label="时长" width="72">
                <template #default="{ row }">
                  {{ row.durationMs ? Math.round(row.durationMs / 1000) + 's' : '-' }}
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="detail-section">
            <h4>限制</h4>
            <el-descriptions :column="2" size="small" border>
              <el-descriptions-item label="每人每天">{{ detail.manifest?.quota?.perUserPerDay ?? '-' }}</el-descriptions-item>
              <el-descriptions-item label="全局每小时">{{ detail.manifest?.quota?.globalPerHour ?? '-' }}</el-descriptions-item>
              <el-descriptions-item label="语音">{{ voiceText }}</el-descriptions-item>
              <el-descriptions-item label="写记忆">{{ memoryWriteText }}</el-descriptions-item>
            </el-descriptions>
          </div>

          <div v-if="configFields.length" class="detail-section">
            <h4>插件声明的可调项（{{ configFields.length }}）</h4>
            <el-table :data="configFields" size="small" border>
              <el-table-column label="配置" min-width="130">
                <template #default="{ row }">
                  <b>{{ row.label || row.key }}</b>
                  <div class="muted">{{ row.key }}</div>
                </template>
              </el-table-column>
              <el-table-column label="类型" width="80">
                <template #default="{ row }">{{ row.type || 'text' }}</template>
              </el-table-column>
              <el-table-column label="默认值" width="90">
                <template #default="{ row }">{{ fmtDefault(row) }}</template>
              </el-table-column>
            </el-table>
          </div>

          <div class="detail-section">
            <h4>安装位置</h4>
            <code class="addr">{{ detail.dir }}</code>
            <div class="muted" style="margin-top: 6px">sha256 {{ (detail.sha256 || '').slice(0, 16) }}…</div>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

interface InstalledRow {
  id: string
  name: string
  version: string
  runtime: string
  status: string
  description: string
  intent?: string
  enabledFor: number[]
}

interface PreviewInfo {
  id: string
  name: string
  version: string
  runtime: string
  intent?: string
  outbound: string[]
  memoryWrite: string
}

const loading = ref(false)
const installing = ref(false)
const pluginEnabled = ref(false)
const bots = ref<number[]>([])
const installed = ref<InstalledRow[]>([])
const runs = ref<any[]>([])
const preview = ref<PreviewInfo | null>(null)
const previewVisible = ref(false)
const pendingFile = ref<File | null>(null)

// ── 插件详情（只读展示包内 manifest，不改状态）────────────────────
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<any>(null)

const detailTitle = computed(() =>
  detail.value ? `${detail.value.manifest?.name || detail.value.id} · 插件详情` : '插件详情',
)

const runtimeLabel = computed(() => {
  const m = detail.value?.manifest
  if (!m) return '-'
  const map: Record<string, string> = {
    data: '数据型（查表，素材在包里）',
    prompt: '提示词型（宿主代调模型）',
    hosted: '作者服务（远端 HTTP）',
    local: '本机服务（本机进程）',
    process: '独立进程',
  }
  return map[m.runtime] || m.runtime
})

const connectionType = computed(() => {
  const m = detail.value?.manifest
  if (!m) return '-'
  if (m.runtime === 'data') return '无 —— 数据型，完全离线'
  if (m.runtime === 'prompt') return '无 —— 由宿主调用模型'
  if (m.runtime === 'hosted') return '作者部署的远端服务'
  if (m.runtime === 'local') return '本机进程（宿主转发）'
  return m.runtime
})

const endpointRows = computed<{ label: string; value: string }[]>(() => {
  const d = detail.value
  const m = d?.manifest
  if (!m) return []
  const rows: { label: string; value: string }[] = []
  if (m.runtime === 'local' && m.local) {
    if (m.local.endpointHint) rows.push({ label: '本地地址', value: m.local.endpointHint })
    if (m.local.invoke) rows.push({ label: '调用路径', value: m.local.invoke })
    if (m.local.health) rows.push({ label: '健康检查', value: m.local.health })
  }
  if (m.runtime === 'hosted' && (d.endpoint || m.hosted?.endpoint)) {
    rows.push({ label: '服务地址', value: d.endpoint || m.hosted.endpoint })
    if (m.hosted?.health) rows.push({ label: '健康检查', value: m.hosted.health })
  }
  if (!rows.length && d.endpoint) rows.push({ label: '端点', value: d.endpoint })
  return rows
})

const outbound = computed<string[]>(() => detail.value?.manifest?.permissions?.network?.outbound || [])
const examples = computed<string[]>(() => detail.value?.manifest?.intent?.examples || [])
const actions = computed<any[]>(() => detail.value?.manifest?.actions || [])
const catalogEntries = computed<any[]>(() => detail.value?.manifest?.catalog?.entries || [])
const configFields = computed<any[]>(() => detail.value?.manifest?.config || [])

const voiceText = computed(() => {
  const s = detail.value?.manifest?.voice?.strategy
  if (!s) return '不发语音'
  if (s === 'audio') return '包里自带音频'
  if (s === 'tts') return '宿主 TTS 合成'
  return s
})

const memoryWriteText = computed(() => {
  const mem = detail.value?.manifest?.memory
  if (!mem || !mem.policy || mem.policy === 'none') return '不写'
  return `${mem.policy} · ${mem.keyTemplate || ''}`
})

const enabledText = computed(() => {
  const e = detail.value?.enabledFor || {}
  const ids = Object.keys(e).filter((k) => e[k])
  return ids.length ? `账号 ${ids.join('、')}` : '未启用'
})

function paramsOf(a: any): any[] {
  if (!a?.params) return []
  return Object.entries(a.params as Record<string, any>).map(([name, v]) => ({ name, ...(v as any) }))
}

function fmtDefault(row: any): string {
  const v = row?.default
  if (v === null || v === undefined || v === '') return '—'
  return typeof v === 'boolean' ? (v ? '开' : '关') : String(v)
}

async function openDetail(row: any) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await call<any>(`/api/plugins/${encodeURIComponent(row.id)}`)
  } catch (e: any) {
    ElMessage.error(e.message || '读取详情失败')
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

// 插件接口统一走真实后端（不进 mock 层，避免开发态被假数据挡住）
async function call<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await fetch(path, {
    credentials: 'include',
    cache: 'no-store',
    ...init,
    headers: { 'X-QQ-Id': localStorage.getItem('activeQq') || '', ...(init.headers || {}) },
  })
  if (!res.ok) throw new Error(`请求失败 ${res.status}`)
  return (await res.json()) as T
}

async function load() {
  loading.value = true
  try {
    const data = await call<{ pluginEnabled: boolean; bots: number[]; installed: InstalledRow[] }>('/api/plugins')
    pluginEnabled.value = data.pluginEnabled
    bots.value = data.bots || []
    installed.value = data.installed || []
    runs.value = await call<any[]>('/api/plugins/runs?limit=50').catch(() => [])
  } catch (e: any) {
    ElMessage.error(e.message || '加载失败')
  } finally {
    loading.value = false
  }
}

async function onPickFile(options: any) {
  const file: File = options.file
  const form = new FormData()
  form.append('file', file)
  installing.value = true
  try {
    const res = await call<any>('/api/plugins/inspect', { method: 'POST', body: form })
    if (!res.ok) {
      ElMessage.error(res.issues?.[0]?.message || '体检未通过')
      return
    }
    preview.value = res.manifest
    pendingFile.value = file
    previewVisible.value = true
  } catch (e: any) {
    ElMessage.error(e.message || '检查失败')
  } finally {
    installing.value = false
  }
}

async function confirmInstall() {
  if (!pendingFile.value) return
  const form = new FormData()
  form.append('file', pendingFile.value)
  installing.value = true
  try {
    const res = await call<any>('/api/plugins/install', { method: 'POST', body: form })
    if (res.ok) {
      ElMessage.success('已安装，去打开开关吧')
      previewVisible.value = false
      pendingFile.value = null
      await load()
    } else {
      ElMessage.error(res.issues?.[0]?.message || '安装失败')
    }
  } catch (e: any) {
    ElMessage.error(e.message || '安装失败')
  } finally {
    installing.value = false
  }
}

async function toggle(row: any, botId: number, value: boolean) {
  const action = value ? 'enable' : 'disable'
  try {
    await call(`/api/plugins/${encodeURIComponent(row.id)}/${action}?botId=${botId}`, { method: 'POST' })
    if (value && !row.enabledFor.includes(botId)) row.enabledFor.push(botId)
    if (!value) row.enabledFor = row.enabledFor.filter((id: number) => id !== botId)
    ElMessage.success(value ? '已启用' : '已停用')
  } catch (e: any) {
    ElMessage.error(e.message || '操作失败')
    await load()
  }
}

async function uninstall(row: any) {
  try {
    await ElMessageBox.confirm(
      `卸载「${row.name}」会从所有账号停用它，并归档它写过的记忆（不删聊天记录）。`,
      '确认卸载',
      { type: 'warning', confirmButtonText: '卸载', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await call(`/api/plugins/${encodeURIComponent(row.id)}`, { method: 'DELETE' })
    ElMessage.success('已卸载')
    await load()
  } catch (e: any) {
    ElMessage.error(e.message || '卸载失败')
  }
}

onMounted(load)
</script>

<style scoped>
.plugins-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.card {
  padding: 18px 20px;
}
.hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.hero-main {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.hero-icon {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-fill-color-light);
}
.hero-title {
  margin: 0 0 4px;
  font-size: 18px;
}
.hero-desc {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  max-width: 620px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.card-head h3 {
  margin: 0;
  font-size: 15px;
}
.head-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
.plugin-name {
  display: flex;
  align-items: center;
  gap: 8px;
}
.plugin-desc {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-top: 2px;
}
.intent {
  font-size: 12px;
  color: var(--el-text-color-regular);
}
.bot-switches {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
}
.bot-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.bot-id {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.preview-note {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.plugin-link {
  font-size: 14px;
  font-weight: 600;
  padding: 0;
}
.detail-body {
  padding-bottom: 24px;
}
.detail-section {
  margin-bottom: 22px;
}
.detail-section h4 {
  margin: 0 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-regular);
}
.detail-note {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.addr {
  font-size: 12px;
  word-break: break-all;
}
.example-chips {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 6px;
}
.action-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 10px;
}
.action-item {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.action-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.action-desc {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.action-params {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}
</style>
