<template>
  <div class="login-wrap">
    <div class="card login-card">
      <h2 class="title">AI Companion</h2>
      <p class="desc">输入管理密码进入控制台</p>
      <el-input v-model="password" type="password" show-password placeholder="管理密码" size="large" @keyup.enter="submit" />
      <el-button type="primary" size="large" class="submit" :loading="loading" @click="submit">进入</el-button>
      <p class="hint">{{ mockLogin ? 'Mock 模式下任意密码可进入' : '使用后端配置的管理密码登录' }}</p>
      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, isMock } from '@/api/client'

const router = useRouter()
const password = ref('')
const loading = ref(false)
const error = ref('')
const mockLogin = isMock('/auth/login')

onMounted(async () => {
  if (mockLogin) return
  // 新标签页里 sessionStorage 是空的，但服务端 cookie 可能仍然有效
  try {
    await api('/status')
    sessionStorage.setItem('dsh-admin', '1')
    router.replace('/dashboard')
  } catch { /* 未登录，留在登录页 */ }
})

async function submit() {
  if (!password.value) { error.value = '请输入密码'; return }
  loading.value = true
  error.value = ''
  try {
    await api('/auth/login', { method: 'POST', body: { password: password.value } })
    sessionStorage.setItem('dsh-admin', '1')
    router.push('/dashboard')
  } catch (e: any) {
    error.value = e?.message ?? '登录失败'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-wrap { height: 100vh; display: grid; place-items: center; background: var(--c-bg); }
.login-card { width: 360px; display: flex; flex-direction: column; gap: 12px; }
.title { margin: 0; font-size: 22px; }
.desc { margin: 0 0 8px; color: var(--c-text-2); font-size: 13px; }
.submit { margin-top: 4px; }
.hint { margin: 0; font-size: 12px; color: var(--c-text-2); }
</style>
