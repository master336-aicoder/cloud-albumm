<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { isDesktop } from '@/desktop/bridge'
import { useConnectionStore } from '@/stores/connection'

const connection = useConnectionStore()
const router = useRouter()

const label = computed(() => {
  if (connection.mode === 'local') return '单机'
  return connection.activeProfile?.name || '远程'
})
const stateClass = computed(() => connection.state)
const title = computed(() =>
  connection.state === 'offline'
    ? `离线：${connection.lastError || '无法连接'}`
    : `在线 · ${connection.latencyMs} ms · ${connection.serverBase}`
)

async function refresh(): Promise<void> {
  await connection.check()
}

function openSettings(): void {
  void router.push('/settings/desktop')
}
</script>

<template>
  <button v-if="isDesktop" type="button" class="conn-badge" :title="title" @click="refresh">
    <span class="dot" :class="stateClass" />
    <span class="label">{{ label }}</span>
    <span class="latency">{{ connection.latencyMs }}ms</span>
    <span class="gear" role="button" title="桌面设置" @click.stop="openSettings">⚙</span>
  </button>
</template>

<style scoped>
.conn-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 1px solid var(--ca-border);
  background: #fff;
  border-radius: 999px;
  padding: 4px 9px;
  font-size: 11px;
  color: #374151;
  cursor: pointer;
  height: 30px;
}
.conn-badge:hover {
  border-color: #a5b4fc;
  background: #f8faff;
}
.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #9ca3af;
}
.dot.online {
  background: #10b981;
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.15);
}
.dot.offline {
  background: #ef4444;
  box-shadow: 0 0 0 3px rgba(239, 68, 68, 0.14);
}
.dot.checking {
  background: #f59e0b;
}
.label {
  font-weight: 600;
  max-width: 90px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.latency {
  color: var(--ca-muted);
}
.gear {
  color: #9ca3af;
  padding: 0 2px;
}
.gear:hover {
  color: var(--ca-brand);
}
</style>