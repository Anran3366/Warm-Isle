<template>
  <div>
    <p class="page-desc">上传台词/小说/聊天记录，系统会在凌晨 00:00–06:00 清洗入库；聊天时会参考其中的说话风格</p>

    <div class="stats">
      <div class="card stat"><span class="label">文档</span><span class="value num">{{ stats.docs }}</span></div>
      <div class="card stat"><span class="label">切片</span><span class="value num">{{ stats.chunks }}</span></div>
      <div class="card stat"><span class="label">风格样本</span><span class="value num">{{ stats.styleChunks }}</span></div>
      <div class="card stat"><span class="label">待处理</span><span class="value num accent">{{ stats.pending }}</span></div>
    </div>

    <div class="toolbar">
      <el-radio-group v-model="category" size="small" @change="reload">
        <el-radio-button value="all">全部</el-radio-button>
        <el-radio-button v-for="c in categories" :key="c" :value="c">{{ c }}</el-radio-button>
      </el-radio-group>
      <div class="spacer" />
      <el-button size="small" @click="processNow" :loading="processing">立即处理队列</el-button>
      <el-button size="small" type="primary" @click="uploadVisible = true">上传文件</el-button>
    </div>

    <div class="card">
      <el-table :data="docs" v-loading="loading" style="width: 100%">
        <el-table-column prop="filename" label="文件名" min-width="220" show-overflow-tooltip />
        <el-table-column prop="category" label="分类" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="row.category === 'auto' ? 'info' : 'primary'">{{ row.category }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="100">
          <template #default="{ row }">{{ typeText(row.parseType) }}</template>
        </el-table-column>
        <el-table-column prop="chunkCount" label="切片" width="80" />
        <el-table-column prop="size" label="大小" width="100">
          <template #default="{ row }">{{ (row.size / 1024).toFixed(0) }} KB</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status) as any">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="uploadedAt" label="上传时间" width="170" />
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="viewChunks(row)">切片</el-button>
            <el-button link type="warning" size="small" @click="reprocess(row)">重处理</el-button>
            <el-button link size="small" @click="toggle(row)">{{ row.enabled ? '禁用' : '启用' }}</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !docs.length" description="还没有文件，点右上角上传" :image-size="80" />
    </div>

    <el-dialog v-model="uploadVisible" title="上传到知识库" width="440px">
      <el-form label-width="70px">
        <el-form-item label="分类">
          <el-select v-model="uploadCategory" style="width: 100%">
            <el-option label="自动判断（推荐）" value="auto" />
            <el-option v-for="c in categories" :key="c" :value="c" :label="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="解析类型">
          <el-select v-model="parseType" style="width: 100%">
            <el-option label="生成人设（从小说抽取角色）" value="persona" />
            <el-option label="台词风格（拆成说话样本）" value="style" />
            <el-option label="仅入库（不处理）" value="raw" />
          </el-select>
          <div class="tip">解析在每天 00:05–06:05 自动执行，上传后先排队</div>
        </el-form-item>
        <el-form-item label="文件">
          <el-upload :auto-upload="false" :limit="1" :on-change="onPick" :file-list="fileList" accept=".md,.txt,.docx">
            <el-button>选择文件</el-button>
            <template #tip><div class="tip">支持 .md / .txt / .docx，单个 ≤30MB</div></template>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" @click="doUpload">上传</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="chunksVisible" :title="`切片预览 · ${currentDoc?.filename ?? ''}`" width="760px">
      <div v-loading="chunksLoading" class="chunk-list">
        <div v-for="c in chunks" :key="c.id" class="chunk">
          <el-tag size="small" :type="c.kind === 'style' ? 'success' : 'info'">{{ c.kind === 'style' ? '台词/风格' : '内容' }}</el-tag>
          <span class="chunk-text">{{ c.text }}</span>
        </div>
        <el-empty v-if="!chunksLoading && !chunks.length" description="暂无切片" :image-size="70" />
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox, type UploadFile } from 'element-plus'
import { api } from '@/api/client'

interface Doc {
  id: number
  filename: string
  category: string
  status: string
  error?: string
  size: number
  chunkCount: number
  uploadedAt: string
  enabled: boolean
}
interface Chunk { id: number; category: string; kind: string; text: string }

const stats = ref({ docs: 0, chunks: 0, styleChunks: 0, pending: 0 })
const categories = ref<string[]>([])
const docs = ref<Doc[]>([])
const category = ref('all')
const loading = ref(false)
const processing = ref(false)

const uploadVisible = ref(false)
const uploadCategory = ref('auto')
const parseType = ref('persona')
const uploading = ref(false)
const fileList = ref<UploadFile[]>([])
const picked = ref<File | null>(null)

const chunksVisible = ref(false)
const chunksLoading = ref(false)
const chunks = ref<Chunk[]>([])
const currentDoc = ref<Doc | null>(null)

onMounted(async () => {
  await loadCategories()
  await reload()
})

async function loadCategories() {
  try {
    const res = await api<{ items: string[] }>('/knowledge/categories')
    categories.value = res.items ?? []
  } catch { /* 分类失败不阻塞 */ }
}

async function reload() {
  loading.value = true
  try {
    const [s, d] = await Promise.all([
      api<typeof stats.value>('/knowledge/stats'),
      api<{ items: Doc[]; total: number }>(`/knowledge/docs?category=${encodeURIComponent(category.value)}&page=1&size=50`)
    ])
    stats.value = s
    docs.value = d.items
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally { loading.value = false }
}

function typeText(t?: string) {
  return ({ persona: '人设', style: '台词', raw: '仅入库' } as Record<string, string>)[t ?? 'style'] ?? '台词'
}

function statusText(s: string) {
  return ({ pending: '待处理', processing: '处理中', done: '已入库', failed: '失败' } as Record<string, string>)[s] ?? s
}
function statusType(s: string) {
  return ({ pending: 'info', processing: 'warning', done: 'success', failed: 'danger' } as Record<string, string>)[s] ?? 'info'
}

function onPick(f: UploadFile) {
  picked.value = (f.raw as File) ?? null
  fileList.value = [f]
}

async function doUpload() {
  if (!picked.value) { ElMessage.warning('请选择文件'); return }
  uploading.value = true
  try {
    const form = new FormData()
    form.append('file', picked.value)
    form.append('category', uploadCategory.value)
    form.append('parseType', parseType.value)
    await api('/knowledge/upload', { method: 'POST', formData: form })
    ElMessage.success('已加入队列，可点「立即处理」或等凌晨自动处理')
    uploadVisible.value = false
    fileList.value = []
    picked.value = null
    await reload()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '上传失败')
  } finally { uploading.value = false }
}

async function processNow() {
  processing.value = true
  try {
    const r = await api<{ processed: number; failed: number }>('/knowledge/process', { method: 'POST' })
    ElMessage.success(`处理完成：成功 ${r.processed ?? 0}，失败 ${r.failed ?? 0}`)
    await reload()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '处理失败')
  } finally { processing.value = false }
}

async function viewChunks(row: any) {
  currentDoc.value = row
  chunksVisible.value = true
  chunksLoading.value = true
  try {
    const r = await api<{ items: Chunk[] }>(`/knowledge/docs/${row.id}/chunks?page=1&size=200`)
    chunks.value = r.items
  } finally { chunksLoading.value = false }
}

async function reprocess(row: any) {
  await api(`/knowledge/docs/${row.id}/reprocess`, { method: 'POST' })
  ElMessage.success('已重新入队')
  await reload()
}

async function toggle(row: any) {
  await api(`/knowledge/docs/${row.id}`, { method: 'PATCH', body: { enabled: !row.enabled } })
  await reload()
}

async function remove(row: any) {
  await ElMessageBox.confirm(`删除「${row.filename}」？切片会一并删除`, '确认', { type: 'warning' })
  await api(`/knowledge/docs/${row.id}`, { method: 'DELETE' })
  ElMessage.success('已删除')
  await reload()
}
</script>

<style scoped>
.stats { display: grid; grid-template-columns: repeat(4, 1fr); gap: 14px; margin-bottom: 16px; }
.stat { display: flex; flex-direction: column; gap: 4px; }
.label { font-size: 13px; color: var(--c-text-2); }
.value { font-size: 24px; font-weight: 600; }
.accent { color: var(--c-primary); }
.toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; flex-wrap: wrap; }
.spacer { flex: 1; }
.tip { font-size: 12px; color: var(--c-text-2); }
.chunk-list { max-height: 60vh; overflow: auto; display: flex; flex-direction: column; gap: 10px; }
.chunk { display: flex; gap: 8px; align-items: flex-start; padding: 8px 10px; border: 1px solid var(--c-border); border-radius: 8px; }
.chunk-text { font-size: 13px; line-height: 1.7; white-space: pre-wrap; }
@media (max-width: 900px) { .stats { grid-template-columns: repeat(2, 1fr); } }
</style>
