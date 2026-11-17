<script setup lang="ts">
import type { ReasonCode, ReasonSeverity } from './reasonPriority'

withDefaults(defineProps<{
  reasonCode: ReasonCode
  title: string
  summary: string
  hint: string
  severity: ReasonSeverity
  actionsVisible?: boolean
}>(), {
  actionsVisible: false
})
</script>

<template>
  <el-alert
    class="face-reason"
    :data-reason="reasonCode"
    :type="severity"
    :closable="false"
    show-icon
    :title="title"
  >
    <p class="face-reason-summary">{{ summary }}</p>
    <p class="face-reason-hint">{{ hint }}</p>
    <div v-if="actionsVisible" class="face-reason-actions">
      <slot name="actions" />
    </div>
  </el-alert>
</template>

<style scoped>
.face-reason {
  margin-bottom: 12px;
}
.face-reason-summary {
  margin: 0 0 4px;
}
.face-reason-hint {
  margin: 0;
  font-size: 12px;
  user-select: text;
}
.face-reason-actions {
  margin-top: 8px;
}
</style>