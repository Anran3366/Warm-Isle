<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="brand">
        <span class="brand-dot" />
        <span class="brand-name">AI Companion</span>
      </div>
      <el-menu :default-active="route.path" router class="menu">
        <el-menu-item
          v-for="item in menuItems"
          :key="item.path"
          :index="item.path"
          @mouseenter="preloadRoute(item.path)"
        >
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </el-menu-item>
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
          <el-button text circle @click="toggleTheme">
            <el-icon :size="18">
              <Moon v-if="isDark" />
              <Sunny v-else />
            </el-icon>
          </el-button>
        </div>
      </el-header>
      <el-main class="main">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <keep-alive :include="cachedViews">
              <component :is="Component" :key="route.path" />
            </keep-alive>
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Odometer, User, Collection, PictureRounded, Microphone,
  ChatDotRound, Setting, Document, Moon, Sunny
} from '@element-plus/icons-vue'
import { api } from '@/api/client'
import type { StatusResp } from '@/api/types'

const route = useRoute()
const router = useRouter()
const status = ref<StatusResp | null>(null)
const title = computed(() => (route.meta.title as string) ?? '')
const isDark = ref(false)
const cachedViews = ref<string[]>([])
const visitedRoutes = ref<Set<string>>(new Set())

const menuItems = [
  { path: '/dashboard', icon: 'Odometer', label: '仪表盘' },
  { path: '/persona', icon: 'User', label: '人设' },
  { path: '/memory', icon: 'Collection', label: '记忆' },
  { path: '/emoji', icon: 'PictureRounded', label: '表情包' },
  { path: '/voice', icon: 'Microphone', label: '语音' },
  { path: '/push', icon: 'ChatDotRound', label: '主动消息' },
  { path: '/settings', icon: 'Setting', label: '设置' },
  { path: '/logs', icon: 'Document', label: '日志' }
]

const routeLoaders: Record<string, () => Promise<any>> = {
  '/dashboard': () => import('@/views/DashboardView.vue'),
  '/persona': () => import('@/views/PersonaView.vue'),
  '/memory': () => import('@/views/MemoryView.vue'),
  '/emoji': () => import('@/views/EmojiView.vue'),
  '/voice': () => import('@/views/VoiceView.vue'),
  '/push': () => import('@/views/PushView.vue'),
  '/settings': () => import('@/views/SettingsView.vue'),
  '/logs': () => import('@/views/LogsView.vue')
}

function preloadRoute(path: string) {
  const loader = routeLoaders[path]
  if (loader && !visitedRoutes.value.has(path)) {
    loader()
  }
}

watch(() => route.path, (path) => {
  visitedRoutes.value.add(path)
  const name = route.name as string
  if (name && !cachedViews.value.includes(name)) {
    cachedViews.value.push(name)
  }
}, { immediate: true })

function initTheme() {
  const stored = localStorage.getItem('theme')
  if (stored) {
    isDark.value = stored === 'dark'
  } else {
    isDark.value = window.matchMedia('(prefers-color-scheme: dark)').matches
  }
  applyTheme()
}

function toggleTheme() {
  isDark.value = !isDark.value
  localStorage.setItem('theme', isDark.value ? 'dark' : 'light')
  applyTheme()
}

function applyTheme() {
  document.documentElement.setAttribute('data-theme', isDark.value ? 'dark' : 'light')
  if (isDark.value) {
    document.documentElement.classList.add('dark')
  } else {
    document.documentElement.classList.remove('dark')
  }
}

onMounted(async () => {
  initTheme()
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

.fade-enter-active,
.fade-leave-active {
  transition: opacity 120ms ease;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
