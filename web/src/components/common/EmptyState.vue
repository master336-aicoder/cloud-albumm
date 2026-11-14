<script setup lang="ts">
import { computed, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'

const props = defineProps<{
  title: string
  description?: string
  icon?: string
  pending?: boolean
  error?: string
}>()

const emit = defineEmits<{ retry: [] }>()
const showDetail = ref(false)
const displayDescription = computed(() => props.description ?? '')
</script>

<template>
  <div class="ca-empty" role="status">
    <div class="empty-icon">{{ icon ?? (pending ? '🧩' : '🖼️') }}</div>
    <div class="empty-title">{{ title }}</div>
    <p v-if="displayDescription" class="ca-muted">{{ displayDescription }}</p>
    <el-alert
      v-if="pending"
      class="pending-alert"
      type="warning"
      :closable="false"
      show-icon
      title="后端契约待接入"
      description="页面与 API 调用已按 doc/11 契约实现；当前服务端尚未注册该接口。"
    />
    <div v-if="error" class="error-line">
      <el-button link type="danger" @click="showDetail = !showDetail">{{ showDetail ? '收起详情' : '查看错误详情' }}</el-button>
      <pre v-if="showDetail" class="error-detail">{{ error }}</pre>
    </div>
    <div class="empty-actions">
      <slot />
      <el-button v-if="error" :icon="Refresh" size="small" @click="emit('retry')">重试</el-button>
    </div>
  </div>
</template>

<style scoped>
.empty-icon {
  font-size: 40px;
  margin-bottom: 10px;
}
.empty-title {
  font-size: 17px;
  font-weight: 700;
  margin-bottom: 6px;
}
.pending-alert {
  max-width: 620px;
  margin: 16px auto 0;
  text-align: left;
}
.error-line {
  margin-top: 12px;
  text-align: left;
  max-width: 720px;
  margin-inline: auto;
}
.error-detail {
  margin: 8px 0 0;
  padding: 10px;
  border-radius: 8px;
  background: #f8fafc;
  color: #64748b;
  font-size: 11px;
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 160px;
  overflow: auto;
}
.empty-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
  margin-top: 16px;
  flex-wrap: wrap;
}
</style>