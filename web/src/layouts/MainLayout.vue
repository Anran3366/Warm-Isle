<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="brand">
        <span class="brand-dot" />
        <span class="brand-name">AI Companion</span>
      </div>
      <el-menu :default-active="route.path" router class="menu">
        <el-menu-item index="/dashboard"><el-icon><Odometer /></el-icon><span>仪表盘</span></el-menu-item>
        <el-menu-item index="/persona"><el-icon><User /></el-icon><span>人设</span></el-menu-item>
        <el-menu-item index="/memory"><el-icon><Collection /></el-icon><span>记忆</span></el-menu-item>
        <el-menu-item index="/emoji"><el-icon><PictureRounded /></el-icon><span>表情包</span></el-menu-item>
        <el-menu-item index="/voice"><el-icon><Microphone /></el-icon><span>语音</span></el-menu-item>
        <el-menu-item index="/push"><el-icon><ChatDotRound /></el-icon><span>主动消息</span></el-menu-item>
        <el-menu-item index="/settings"><el-icon><Setting /></el-icon><span>设置</span></el-menu-item>
        <el-menu-item index="/logs"><el-icon><Document /></el-icon><span>日志</span></el-menu-item>
      </el-menu>
      <div class="aside-foot">
        <el-button text size="small" @click="logout">退出登录</el-button>
      </div>
    </el-aside>

    <el-container>
      <el-header class="header">
        <div class="header-left">
          <h1 class="page-title">{{ title }}</h1>
        </div>
        <div class="header-right">
          <el-tag :type="status?.bot.online ? 'success' : 'info'" size="small" effect="plain">
            {{ status?.bot.online ? '在线' : '离线' }}
          </el-tag>
          <span class="muted">今日 ¥{{ status?.today.cost.toFixed(2) ?? '0.00' }}</span>
          <span class="muted">{{ status?.today.messages ?? 0 }} 条消息</span>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '@/api/client'
import type { StatusResp } from '@/api/types'

const route = useRoute()
const router = useRouter()
const status = ref<StatusResp | null>(null)
const title = computed(() => (route.meta.title as string) ?? '')

onMounted(async () => {
  try { status.value = await api<StatusResp>('/status') } catch { /* 顶栏失败不阻塞页面 */ }
})

function logout() {
  sessionStorage.removeItem('dsh-admin')
  router.push('/login')
}
</script>

<style scoped>
.layout { height: 100vh; }
.aside {
  background: var(--c-surface);
  border-right: 1px solid var(--c-border);
  display: flex; flex-direction: column;
}
.brand { display: flex; align-items: center; gap: 8px; padding: 20px 20px 12px; font-weight: 600; }
.brand-dot { width: 10px; height: 10px; border-radius: 50%; background: var(--c-primary); }
.menu { border-right: none; flex: 1; }
.aside-foot { padding: 12px 20px; border-top: 1px solid var(--c-border); }
.header {
  display: flex; align-items: center; justify-content: space-between;
  background: transparent; border-bottom: 1px solid var(--c-border);
}
.header-right { display: flex; align-items: center; gap: 12px; }
.muted { color: var(--c-text-2); font-size: 13px; }
.main { padding: 24px; overflow: auto; }
</style>
