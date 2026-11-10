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
              <b>{{ row.name }}</b>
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
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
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
</style>
