<template>
  <div class="placeholder">
    <h3>主动消息</h3>
    <p>此页面待实现。</p>
    <p class="hint">
      接口见 <code>docs/api-contract.md</code>，类型见 <code>src/api/types.ts</code>，
      请求统一用 <code>import { api } from '@/api/client'</code>。
    </p>
    <p class="hint">Mock 模式下可直接拿到示例数据。</p>
  </div>
</template>

<script setup lang="ts">
// TODO(Qoder): 实现「主动消息」页面
</script>

<style scoped>
.placeholder { padding: 40px; color: var(--c-text-2); }
.placeholder h3 { color: var(--c-text); margin: 0 0 8px; }
.hint { font-size: 13px; line-height: 1.8; }
code { background: var(--c-primary-weak); padding: 1px 5px; border-radius: 4px; }
</style>
