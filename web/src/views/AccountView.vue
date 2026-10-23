<template>
  <div>
    <p class="page-desc">管理机器人 QQ 账号：扫码登录、查看状态、下线</p>

    <div class="card account-card" v-loading="loading">
      <div class="avatar">{{ online ? '🟢' : '⚪' }}</div>
      <div class="info">
        <div class="row">
          <span class="name">{{ selfId ? 'QQ ' + selfId : '未登录' }}</span>
          <el-tag size="small" :type="online ? 'success' : 'info'">{{ online ? '在线' : '离线' }}</el-tag>
        </div>
        <div class="meta">
          <span>容器：{{ container }}</span>
          <span v-if="connectedAt">连接于 {{ connectedAt }}</span>
        </div>
      </div>
      <div class="actions">
        <el-button type="primary" :loading="starting" @click="startLogin">
          {{ online ? '重新登录' : '添加账号' }}
        </el-button>
        <el-button type="danger" plain :disabled="!online" :loading="loggingOut" @click="logout">下线</el-button>
      </div>
    </div>

    <el-dialog v-model="qrVisible" title="用手机 QQ 扫码登录机器人" width="360px" @closed="stopPolling">
      <div class="qr-wrap">
        <img v-if="qrSrc" :src="qrSrc" class="qr-img" alt="登录二维码" />
        <div v-else class="qr-empty">二维码生成中…（NapCat 重启约需 10–20 秒）</div>
        <p class="qr-hint">{{ qrHint }}</p>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/api/client'

const loading = ref(false)
const online = ref(false)
const selfId = ref(0)
const container = ref('unknown')
const connectedAt = ref('')
const starting = ref(false)
const loggingOut = ref(false)

const qrVisible = ref(false)
const qrSrc = ref('')
const qrHint = ref('')
let timer: number | undefined
let attempts = 0

async function load() {
  loading.value = true
  try {
    const s = await api<{ online: boolean, selfId: number, container: string, connectedAt?: string }>('/account')
    online.value = s.online
    selfId.value = s.selfId
    container.value = s.container
    connectedAt.value = s.connectedAt ?? ''
  } catch (e: any) {
    ElMessage.error(e?.message ?? '读取账号状态失败')
  } finally {
    loading.value = false
  }
}

async function startLogin() {
  if (online.value) {
    await ElMessageBox.confirm('重新登录会先让当前账号下线，确定继续？', '提示', { type: 'warning' })
  }
  starting.value = true
  qrSrc.value = ''
  qrHint.value = '正在重启 NapCat…'
  qrVisible.value = true
  attempts = 0
  try {
    await api('/account/login', { method: 'POST' })
    poll()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '启动登录失败')
  } finally {
    starting.value = false
  }
}

function poll() {
  stopPolling()
  timer = window.setInterval(async () => {
    attempts++
    try {
      const s = await api<{ online: boolean, selfId: number, qrcodeAvailable: boolean }>('/account')
      if (s.online) {
        qrHint.value = `登录成功，QQ ${s.selfId}`
        stopPolling()
        qrVisible.value = false
        await load()
        ElMessage.success(`机器人已上线：${s.selfId}`)
        return
      }
      if (s.qrcodeAvailable) {
        qrSrc.value = `/api/account/qrcode?ts=${Date.now()}`
        qrHint.value = attempts < 15 ? '请用手机 QQ 扫码' : '二维码可能已过期，可关闭重试'
      } else {
        qrHint.value = '等待 NapCat 生成二维码…'
      }
    } catch { /* 忽略单次失败 */ }
  }, 2000)
}

function stopPolling() {
  if (timer) window.clearInterval(timer)
  timer = undefined
}

async function logout() {
  await ElMessageBox.confirm('下线后机器人将停止回复，看门狗也会暂停。确定？', '确认下线', { type: 'warning' })
  loggingOut.value = true
  try {
    await api('/account/logout', { method: 'POST' })
    ElMessage.success('已下线')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '下线失败')
  } finally {
    loggingOut.value = false
  }
}

onMounted(load)
onBeforeUnmount(stopPolling)
</script>

<style scoped>
.account-card { display: flex; align-items: center; gap: 18px; padding: 22px; }
.avatar {
  width: 62px; height: 62px; border-radius: 18px; display: grid; place-items: center;
  font-size: 26px; background: var(--c-bg-soft, #f3f5fa);
}
.info { flex: 1; display: flex; flex-direction: column; gap: 6px; }
.row { display: flex; align-items: center; gap: 10px; }
.name { font-size: 17px; font-weight: 600; }
.meta { display: flex; gap: 16px; font-size: 12px; color: var(--c-text-2); flex-wrap: wrap; }
.actions { display: flex; gap: 10px; }
.qr-wrap { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.qr-img { width: 260px; height: 260px; border-radius: 12px; background: #fff; padding: 8px; }
.qr-empty {
  width: 260px; height: 260px; display: grid; place-items: center; text-align: center;
  border-radius: 12px; background: var(--c-bg-soft, #f3f5fa); font-size: 13px; color: var(--c-text-2);
}
.qr-hint { margin: 0; font-size: 13px; color: var(--c-text-2); }
@media (max-width: 720px) {
  .account-card { flex-wrap: wrap; }
  .actions { width: 100%; }
}
</style>
