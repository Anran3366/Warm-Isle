<template>
  <div>
    <p class="page-desc">每个账号是一个独立的 NapCat 实例，互不影响；扫码登录、下线都在这里</p>

    <div class="toolbar">
      <el-button type="primary" :loading="creating" @click="createAccount">添加账号</el-button>
      <el-button @click="load" :loading="loading">刷新</el-button>
      <span class="hint">已添加 {{ items.length }} 个</span>
    </div>

    <div class="list">
      <div v-for="a in items" :key="a.id" class="card account-item">
        <div class="avatar">{{ a.online ? '🟢' : '⚪' }}</div>
        <div class="info">
          <div class="row">
            <span class="name">{{ a.name || ('账号 ' + a.id) }}</span>
            <el-tag size="small" :type="a.online ? 'success' : 'info'">{{ a.online ? '在线' : '离线' }}</el-tag>
            <el-tag v-if="a.qqId" size="small" type="primary">QQ {{ a.qqId }}</el-tag>
          </div>
          <div class="meta">
            <span>{{ a.container }}</span>
            <span>WS {{ a.wsPort }}</span>
          </div>
        </div>
        <div class="actions">
          <el-button size="small" @click="openQr(a)">{{ a.online ? '查看' : '扫码登录' }}</el-button>
          <el-button size="small" type="danger" plain :disabled="!a.online" @click="logout(a)">下线</el-button>
        </div>
      </div>
      <el-empty v-if="!loading && !items.length" description="还没有账号" :image-size="80" />
    </div>

    <el-dialog v-model="qrVisible" :title="`扫码登录 · ${current?.name ?? ''}`" width="360px" @closed="stopPoll">
      <div class="qr-wrap">
        <img v-if="qrSrc" :src="qrSrc" class="qr-img" alt="二维码" />
        <div v-else class="qr-empty">二维码生成中…（新实例启动约 10–20 秒）</div>
        <p class="qr-hint">{{ qrHint }}</p>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/client'

interface Account {
  id: number
  qqId?: number
  name?: string
  container: string
  wsPort: number
  online: boolean
  qrcode?: boolean
}

const items = ref<Account[]>([])
const loading = ref(false)
const creating = ref(false)

const qrVisible = ref(false)
const qrSrc = ref('')
const qrHint = ref('')
const current = ref<Account | null>(null)
let timer: number | undefined

async function load() {
  loading.value = true
  try {
    const r = await api<{ items: Account[] }>('/account/list')
    items.value = r.items ?? []
    if (current.value) {
      const fresh = items.value.find(x => x.id === current.value!.id)
      if (fresh?.online) {
        stopPoll()
        qrVisible.value = false
        ElMessage.success(`已上线：${fresh.qqId ?? ''}`)
      }
    }
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

async function createAccount() {
  creating.value = true
  try {
    const r = await api<{ ok: boolean, id: number, message?: string }>('/account/create', {
      method: 'POST',
      body: { name: `账号 ${items.value.length + 1}` }
    })
    if (!r.ok) {
      ElMessage.error(r.message ?? '创建失败')
      return
    }
    await load()
    const a = items.value.find(x => x.id === r.id)
    if (a) openQr(a)
  } finally {
    creating.value = false
  }
}

function openQr(a: Account) {
  current.value = a
  qrSrc.value = ''
  qrHint.value = '等待 NapCat 生成二维码…'
  qrVisible.value = true
  poll()
}

function poll() {
  stopPoll()
  timer = window.setInterval(async () => {
    if (!current.value) return
    try {
      const a = await api<Account>(`/account/${current.value.id}`)
      if (a.online) {
        stopPoll()
        qrVisible.value = false
        ElMessage.success(`已上线：${a.qqId ?? ''}`)
        await load()
        return
      }
      if (a.qrcode) {
        qrSrc.value = `/api/account/${a.id}/qrcode?ts=${Date.now()}`
        qrHint.value = '用手机 QQ 扫码登录'
      }
    } catch { /* 忽略 */ }
  }, 2000)
}

function stopPoll() {
  if (timer) window.clearInterval(timer)
  timer = undefined
}

async function logout(a: Account) {
  await ElMessageBox.confirm(`下线「${a.name || a.id}」？该号将停止回复`, '确认', { type: 'warning' })
  await api(`/account/${a.id}/logout`, { method: 'POST' })
  ElMessage.success('已下线')
  await load()
}

onMounted(load)
onBeforeUnmount(stopPoll)
</script>

<style scoped>
.toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
.hint { font-size: 12px; color: var(--c-text-2); }
.list { display: flex; flex-direction: column; gap: 12px; }
.account-item { display: flex; align-items: center; gap: 16px; padding: 18px; }
.avatar { width: 52px; height: 52px; border-radius: 16px; display: grid; place-items: center; font-size: 22px; background: var(--c-bg-soft, #f3f5fa); }
.info { flex: 1; display: flex; flex-direction: column; gap: 6px; }
.row { display: flex; align-items: center; gap: 8px; }
.name { font-weight: 600; }
.meta { display: flex; gap: 14px; font-size: 12px; color: var(--c-text-2); }
.qr-wrap { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.qr-img { width: 240px; height: 240px; border-radius: 12px; background: #fff; padding: 8px; }
.qr-empty { width: 240px; height: 240px; display: grid; place-items: center; text-align: center; border-radius: 12px; background: var(--c-bg-soft, #f3f5fa); font-size: 13px; color: var(--c-text-2); }
.qr-hint { margin: 0; font-size: 13px; color: var(--c-text-2); }
</style>
