<template>
  <div class="voice-page">
    <div v-if="loading" class="card">
      <el-skeleton :rows="6" animated />
    </div>

    <template v-else-if="!error">
      <div class="card form-card">
        <h3 class="section-title">语音配置</h3>
        <el-form :model="form" label-width="100px" class="voice-form">
          <el-form-item label="语音引擎">
            <el-select v-model="form.provider" style="width: 200px">
              <el-option label="Mimo" value="mimo" />
              <el-option label="Edge TTS" value="edge" />
            </el-select>
          </el-form-item>
          <el-form-item label="音色">
            <el-select v-model="form.voice" style="width: 200px">
              <el-option label="温暖女声" value="female_warm" />
              <el-option label="甜美女声" value="female_sweet" />
              <el-option label="沉稳男声" value="male_calm" />
            </el-select>
          </el-form-item>
          <el-form-item label="语速">
            <el-slider v-model="form.speed" :min="0.5" :max="2.0" :step="0.1" show-stops style="max-width: 320px" />
          </el-form-item>
          <el-form-item label="启用语音">
            <el-switch v-model="form.enabled" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="saving" @click="save">保存配置</el-button>
            <span v-if="isDirty" class="unsaved-hint">有未保存的修改</span>
          </el-form-item>
        </el-form>
      </div>

      <div class="card test-card">
        <h3 class="section-title">试听</h3>
        <div class="test-row">
          <el-input v-model="testText" placeholder="输入要测试的文字…" style="max-width: 400px" />
          <el-button type="primary" :loading="testing" :disabled="!testText.trim()" @click="test">
            <el-icon><Microphone /></el-icon>生成语音
          </el-button>
        </div>
        <div v-if="testUrl" class="test-result">
          <el-tag type="success" effect="plain" round>生成成功</el-tag>
          <span class="muted">{{ testUrl }}</span>
        </div>
        <div v-else-if="testError" class="test-placeholder error">
          <span>生成失败：{{ testError }}</span>
          <el-button text size="small" type="primary" @click="test">重试</el-button>
        </div>
        <div v-else class="test-placeholder">
          还没有试听结果，输入一句话生成语音试试。
        </div>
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
defineOptions({ name: 'VoiceView' })
import { ref, watch, onMounted } from 'vue'
import { Microphone, WarningFilled } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { api } from '@/api/client'
import type { VoiceConfig } from '@/api/types'
import { useUnsavedGuard } from '@/composables/useUnsavedGuard'

const { isDirty, markDirty, markClean } = useUnsavedGuard()

const form = ref({ provider: 'mimo', voice: 'female_warm', speed: 1.0, enabled: true })
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const testing = ref(false)
const testText = ref('')
const testUrl = ref('')
const testError = ref('')

watch(form, () => markDirty(), { deep: true })

async function loadData() {
  loading.value = true
  error.value = ''
  try {
    const cfg = await api<VoiceConfig>('/voice/config')
    form.value = { ...cfg }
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
    await api('/voice/config', { method: 'PUT', body: form.value })
    markClean()
    ElMessage.success('配置已保存')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

async function test() {
  if (!testText.value.trim()) return
  testing.value = true
  testUrl.value = ''
  testError.value = ''
  try {
    const res = await api<{ fileUrl: string }>('/voice/test', {
      method: 'POST',
      body: { text: testText.value }
    })
    testUrl.value = res.fileUrl
    ElMessage.success('语音已生成')
  } catch (e: any) {
    testError.value = e?.message ?? '生成失败'
    ElMessage.error(testError.value)
  } finally {
    testing.value = false
  }
}

onMounted(() => loadData())
</script>

<style scoped>
.voice-page { display: flex; flex-direction: column; gap: 16px; }
.form-card, .test-card { max-width: 600px; }
.section-title { margin: 0 0 16px; font-size: 15px; font-weight: 600; }
.voice-form { display: flex; flex-direction: column; gap: 4px; }
.test-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.test-result { display: flex; align-items: center; gap: 10px; margin-top: 12px; }
.test-placeholder {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  margin-top: 12px; padding: 11px 12px; border-radius: 10px;
  border: 1px dashed var(--c-border); color: var(--c-text-2);
  font-size: 12.5px; line-height: 1.6;
}
.test-placeholder.error { border-color: var(--c-danger); }
.muted { color: var(--c-text-2); font-size: 13px; }
.unsaved-hint { margin-left: 12px; color: var(--c-warn); font-size: 12px; }
.error-card { display: flex; flex-direction: column; align-items: center; gap: 12px; padding: 48px; color: var(--c-text-2); }

@media (max-width: 768px) {
  .form-card, .test-card { max-width: 100%; }
  .test-row { flex-direction: column; align-items: stretch; }
  .test-row :deep(.el-input), .test-row :deep(.el-button) { width: 100%; }
}
</style>
