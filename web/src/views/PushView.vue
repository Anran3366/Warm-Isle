<template>
  <div class="push-page">
    <div v-if="loading" class="skeleton-block">
      <el-skeleton class="card" :rows="8" animated />
    </div>

    <template v-else-if="!error">
      <div class="card config-card">
        <div class="config-head">
          <h3 class="section-title">推送配置</h3>
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="关闭" />
        </div>

        <el-form :model="form" label-width="100px" class="push-form">
          <el-form-item label="早安时段">
            <el-time-picker
              v-model="morningRange"
              is-range
              format="HH:mm"
              value-format="HH:mm"
              range-separator="至"
              start-placeholder="开始"
              end-placeholder="结束"
              style="width: 260px"
            />
          </el-form-item>
          <el-form-item label="晚安时段">
            <el-time-picker
              v-model="nightRange"
              is-range
              format="HH:mm"
              value-format="HH:mm"
              range-separator="至"
              start-placeholder="开始"
              end-placeholder="结束"
              style="width: 260px"
            />
          </el-form-item>
          <el-form-item label="空闲触发">
            <el-input-number v-model="form.idleHours" :min="1" :max="24" />
            <span class="form-suffix">小时无消息后触发</span>
          </el-form-item>
          <el-form-item label="每日上限">
            <el-input-number v-model="form.dailyLimit" :min="1" :max="10" />
            <span class="form-suffix">条/天</span>
          </el-form-item>
          <el-form-item label="免打扰">
            <el-time-picker
              v-model="quietRange"
              is-range
              format="HH:mm"
              value-format="HH:mm"
              range-separator="至"
              start-placeholder="开始"
              end-placeholder="结束"
              style="width: 260px"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="saving" @click="save">保存配置</el-button>
            <el-button :loading="testing" @click="testPush">测试发送</el-button>
            <span v-if="isDirty" class="unsaved-hint">有未保存的修改</span>
          </el-form-item>
        </el-form>
      </div>

      <div class="card">
        <div class="table-toolbar">
          <h3 class="section-title">发送历史</h3>
          <el-button-group size="small" class="density-toggle">
            <el-button :type="density === 'standard' ? 'primary' : 'default'" @click="density = 'standard'">标准</el-button>
            <el-button :type="density === 'compact' ? 'primary' : 'default'" @click="density = 'compact'">紧凑</el-button>
          </el-button-group>
        </div>
        <EmptyState
          v-if="history.length === 0"
          title="还没有主动消息记录"
          desc="配置好推送规则后，机器人会主动找你聊天"
          :illustration="emptyPush"
        />
        <el-table v-else :data="history" stripe :class="'density-' + density" max-height="400">
          <el-table-column label="类型" width="90" sortable sort-by="type">
            <template #default="{ row }">
              <el-tag size="small" effect="plain" :type="pushTypeTag(row.type)">{{ pushTypeLabel(row.type) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="content" label="内容" min-width="200" show-overflow-tooltip />
          <el-table-column label="发送时间" width="160" sortable sort-by="sentAt">
            <template #default="{ row }">
              <span class="muted num">{{ formatRelativeTime(row.sentAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="已回复" width="80" align="center" sortable sort-by="replied">
            <template #default="{ row }">
              <el-tag :type="row.replied ? 'success' : 'info'" size="small" effect="plain" round>
                {{ row.replied ? '是' : '否' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </template>

    <div v-else class="card error-card">
      <el-icon :size="40" color="var(--c-danger)"><WarningFilled /></el-icon>
      <p>加载失败：{{ error }}</p>
      <el-button type="primary" @click="loadData">重试</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'PushView' })
import { ref, computed, watch, onMounted } from 'vue'
import { ChatDotRound, WarningFilled } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { api } from '@/api/client'
import type { PushConfig, PushRecord, Page } from '@/api/types'
import EmptyState from '@/components/EmptyState.vue'
import emptyPush from '@/assets/illustrations/empty-push.svg'
import { formatRelativeTime } from '@/utils/format'
import { useUnsavedGuard } from '@/composables/useUnsavedGuard'

const { isDirty, markDirty, markClean } = useUnsavedGuard()

const form = ref<PushConfig>({
  enabled: true,
  morning: { start: '08:30', end: '09:30' },
  night: { start: '22:30', end: '23:30' },
  idleHours: 6,
  dailyLimit: 3,
  quietStart: '23:30',
  quietEnd: '08:00'
})
const history = ref<PushRecord[]>([])
const loading = ref(true)
const saving = ref(false)
const testing = ref(false)
const error = ref('')
const density = ref<'standard' | 'compact'>('standard')

watch(form, () => markDirty(), { deep: true })

const morningRange = computed({
  get: () => [form.value.morning.start, form.value.morning.end],
  set: (v: string[]) => { form.value.morning.start = v[0]; form.value.morning.end = v[1] }
})
const nightRange = computed({
  get: () => [form.value.night.start, form.value.night.end],
  set: (v: string[]) => { form.value.night.start = v[0]; form.value.night.end = v[1] }
})
const quietRange = computed({
  get: () => [form.value.quietStart, form.value.quietEnd],
  set: (v: string[]) => { form.value.quietStart = v[0]; form.value.quietEnd = v[1] }
})

const pushTypeLabel = (t: string) => ({ schedule: '定时', followup: '跟进', idle: '空闲' }[t] ?? t)
const pushTypeTag = (t: string): 'info' | 'success' | 'warning' | 'danger' =>
  ({ schedule: 'info', followup: 'success', idle: 'warning' }[t] ?? 'info') as 'info' | 'success' | 'warning' | 'danger'

async function loadData() {
  loading.value = true
  error.value = ''
  try {
    const [cfg, page] = await Promise.all([
      api<PushConfig>('/push/config'),
      api<Page<PushRecord>>('/push/history?page=1&size=50')
    ])
    form.value = { ...cfg }
    history.value = page.items
    markClean()
  } catch (e: any) {
    error.value = e?.message ?? '未知错误'
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  try {
    await api('/push/config', { method: 'PUT', body: form.value })
    markClean()
    ElMessage.success('配置已保存')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

async function testPush() {
  testing.value = true
  try {
    await api('/push/test', { method: 'POST', body: { type: 'followup' } })
    ElMessage.success('测试消息已发送')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '发送失败')
  } finally {
    testing.value = false
  }
}

onMounted(() => loadData())
</script>

<style scoped>
.push-page { display: flex; flex-direction: column; gap: 16px; }
.config-card { max-width: 640px; }
.config-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; }
.section-title { margin: 0; font-size: 15px; font-weight: 600; }
.table-toolbar { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.density-toggle { flex-shrink: 0; }
.density-standard :deep(.el-table__row) { height: 48px; }
.density-compact :deep(.el-table__row) { height: 34px; }
.density-compact :deep(.el-table__cell) { padding: 4px 0; }
.push-form { display: flex; flex-direction: column; gap: 4px; }
.form-suffix { margin-left: 8px; color: var(--c-text-2); font-size: 12px; }
.unsaved-hint { margin-left: 12px; color: var(--c-warn); font-size: 12px; }
.muted { color: var(--c-text-2); font-size: 12px; }
.empty-state { display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 36px; color: var(--c-text-2); font-size: 13px; }
.error-card { display: flex; flex-direction: column; align-items: center; gap: 12px; padding: 48px; color: var(--c-text-2); }

@media (max-width: 768px) {
  .config-card { max-width: 100%; }
  .push-form :deep(.el-form-item) { flex-direction: column; align-items: flex-start; }
  .push-form :deep(.el-form-item__label) { width: auto !important; margin-bottom: 4px; }
  .push-form :deep(.el-input-number), .push-form :deep(.el-time-picker) { width: 100% !important; }
  .push-form :deep(.el-button) { width: 100%; }
}
</style>
