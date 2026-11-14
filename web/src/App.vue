<script setup lang="ts">
import { onMounted } from 'vue'
import ErrorBoundary from '@/components/common/ErrorBoundary.vue'
import { isDesktop, native } from '@/desktop/bridge'

onMounted(async () => {
  if (!isDesktop) return
  try {
    const info = await native.info()
    if (!info?.startHidden) {
      await native.showWindow()
    }
  } catch {
    // 主窗口已由 Rust 侧控制，忽略首次展示失败
  }
})
</script>

<template>
  <ErrorBoundary>
    <router-view />
  </ErrorBoundary>
</template>