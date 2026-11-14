<script setup lang="ts">
import { onErrorCaptured, ref } from 'vue'

const error = ref<Error | null>(null)
const detail = ref('')

onErrorCaptured((err) => {
  error.value = err instanceof Error ? err : new Error(String(err))
  detail.value = error.value.stack ?? error.value.message
  return false
})

function reload(): void {
  error.value = null
  window.location.reload()
}
</script>

<template>
  <div v-if="error" class="error-boundary ca-page">
    <div class="ca-card">
      <el-result icon="error" title="页面渲染出错" :sub-title="error.message">
        <template #extra>
          <el-button type="primary" @click="reload">重新加载</el-button>
          <el-button @click="detail = detail ? '' : (error.stack ?? '')">{{ detail ? '收起详情' : '查看详情' }}</el-button>
        </template>
      </el-result>
      <pre v-if="detail" class="detail">{{ detail }}</pre>
    </div>
  </div>
  <slot v-else />
</template>

<style scoped>
.error-boundary {
  min-height: 60vh;
  display: grid;
  place-items: center;
}
.detail {
  margin: 0 auto;
  max-width: 900px;
  max-height: 240px;
  overflow: auto;
  background: #f8fafc;
  border-radius: 8px;
  padding: 10px;
  font-size: 11px;
  color: #64748b;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>