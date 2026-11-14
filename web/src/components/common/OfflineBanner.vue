<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'

const offline = ref(!navigator.onLine)
const update = () => {
  offline.value = !navigator.onLine
}
onMounted(() => {
  window.addEventListener('online', update)
  window.addEventListener('offline', update)
})
onBeforeUnmount(() => {
  window.removeEventListener('online', update)
  window.removeEventListener('offline', update)
})
</script>

<template>
  <el-alert
    v-if="offline"
    class="offline-banner"
    type="warning"
    :closable="false"
    show-icon
    title="网络已断开"
    description="浏览与播放将使用已缓存的缩略图；恢复网络后会自动重试。"
  />
</template>

<style scoped>
.offline-banner {
  border-radius: 0;
}
</style>