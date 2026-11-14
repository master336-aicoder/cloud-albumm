<script setup lang="ts">
import { onBeforeUnmount, onMounted } from 'vue'
import { isDesktop } from '@/desktop/bridge'
import { applyWatchers, bindWatcherEvents } from '@/desktop/watchers'

let unsubscribe: (() => void) | null = null

onMounted(async () => {
  if (!isDesktop) return
  await applyWatchers()
  unsubscribe = await bindWatcherEvents()
})

onBeforeUnmount(() => {
  unsubscribe?.()
})
</script>

<template>
  <span hidden />
</template>