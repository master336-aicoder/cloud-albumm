<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { withToken } from '@/api/token'
import { firstColor } from '@/utils/format'

const props = withDefaults(
  defineProps<{
    src: string
    alt: string
    placeholder?: string
    ratio?: number
    fit?: 'cover' | 'contain'
    eager?: boolean
  }>(),
  { fit: 'cover', eager: false }
)

const emit = defineEmits<{ load: []; error: [] }>()

const host = ref<HTMLElement | null>(null)
const visible = ref(props.eager)
const loaded = ref(false)
const failed = ref(false)
const attempts = ref(0)
let observer: IntersectionObserver | null = null
let retryTimer: number | undefined

const background = computed(() => firstColor(props.placeholder))
const resolvedSrc = computed(() => withToken(props.src))
const aspect = computed(() => (props.ratio && props.ratio > 0 ? props.ratio : 4 / 3))

onMounted(() => {
  if (visible.value || !host.value) return
  observer = new IntersectionObserver(
    (entries) => {
      if (entries.some((entry) => entry.isIntersecting)) {
        visible.value = true
        observer?.disconnect()
      }
    },
    { rootMargin: '800px' }
  )
  observer.observe(host.value)
})

watch(
  () => props.src,
  () => {
    loaded.value = false
    failed.value = false
    attempts.value = 0
    if (retryTimer) window.clearTimeout(retryTimer)
  }
)

onBeforeUnmount(() => {
  observer?.disconnect()
  if (retryTimer) window.clearTimeout(retryTimer)
})

function onLoad(): void {
  loaded.value = true
  emit('load')
}

function onError(): void {
  if (attempts.value < 2) {
    attempts.value += 1
    retryTimer = window.setTimeout(() => {
      failed.value = false
      loaded.value = false
      // 修改 query 强制重新请求
      const img = host.value?.querySelector('img')
      if (img) img.src = `${resolvedSrc.value}${resolvedSrc.value.includes('?') ? '&' : '?'}retry=${attempts.value}`
    }, 1000)
    return
  }
  failed.value = true
  emit('error')
}

function retry(): void {
  attempts.value = 0
  failed.value = false
  loaded.value = false
  const img = host.value?.querySelector('img')
  if (img) img.src = `${resolvedSrc.value}${resolvedSrc.value.includes('?') ? '&' : '?'}reload=${Date.now()}`
}
</script>

<template>
  <div
    ref="host"
    class="ca-lazy"
    :style="{ aspectRatio: String(aspect), backgroundColor: background }"
  >
    <img
      v-if="visible && !failed"
      :src="resolvedSrc"
      :alt="alt"
      loading="lazy"
      decoding="async"
      :style="{ objectFit: fit }"
      :class="{ loaded }"
      @load="onLoad"
      @error="onError"
    />
    <div v-if="!loaded && !failed" class="ca-lazy-shimmer" aria-hidden="true" />
    <button v-if="failed" type="button" class="ca-lazy-fail" title="加载失败，点击重试" @click.stop="retry">
      <span aria-hidden="true">⚠</span>
      <span>重试</span>
    </button>
  </div>
</template>

<style scoped>
.ca-lazy {
  position: relative;
  width: 100%;
  overflow: hidden;
  background-size: cover;
}
.ca-lazy img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  opacity: 0;
  transition: opacity 0.2s ease;
  display: block;
}
.ca-lazy img.loaded {
  opacity: 1;
}
.ca-lazy-shimmer {
  position: absolute;
  inset: 0;
  background: linear-gradient(100deg, transparent 20%, rgba(255, 255, 255, 0.35) 45%, transparent 70%);
  background-size: 200% 100%;
  animation: shine 1.4s infinite;
}
.ca-lazy-fail {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: center;
  justify-content: center;
  border: 0;
  color: #8a909c;
  font-size: 12px;
  background: #eceef3;
  cursor: pointer;
}
@keyframes shine {
  from {
    background-position: 150% 0;
  }
  to {
    background-position: -50% 0;
  }
}
</style>