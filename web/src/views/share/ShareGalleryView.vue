<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, ArrowRight, Download, Lock, Refresh } from '@element-plus/icons-vue'
import type { ShareMeta, TimelineItem } from '@/api/types'
import { applyShareSession, shareSession, visitorApi, withShareSession } from '@/api/modules/share'
import { ApiError } from '@/api/http'
import LazyImage from '@/components/media/LazyImage.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import { aspectRatio, formatDate, formatDuration } from '@/utils/format'

const route = useRoute()
const token = computed(() => String(route.params.token ?? ''))

const meta = ref<ShareMeta | null>(null)
const loading = ref(true)
const errorStatus = ref<number | null>(null)
const errorText = ref('')
const password = ref('')
const unlocking = ref(false)
const unlockError = ref('')
const attemptsLeft = ref<number | null>(null)
const items = ref<TimelineItem[]>([])
const cursor = ref<string | null>(null)
const hasMore = ref(true)
const loadingItems = ref(false)
const lightbox = ref(-1)
const unlocked = ref(false)

const needsUnlock = computed(() => Boolean(meta.value?.requiresPassword) && !unlocked.value)
const currentItem = computed(() => (lightbox.value >= 0 ? items.value[lightbox.value] : null))
const currentImage = computed(() => {
  const item = currentItem.value
  if (!item) return ''
  if (item.type === 'video') return withShareSession(visitorApi.contentUrl(token.value, item.id))
  return withShareSession(visitorApi.thumbUrl(token.value, item.id, 'l'))
})

function setMetaTag(property: string, content: string): void {
  let element = document.querySelector(`meta[property="${property}"]`)
  if (!element) {
    element = document.createElement('meta')
    element.setAttribute('property', property)
    document.head.appendChild(element)
  }
  element.setAttribute('content', content)
}

async function loadMeta(): Promise<void> {
  loading.value = true
  errorStatus.value = null
  errorText.value = ''
  items.value = []
  try {
    const data = await visitorApi.meta(token.value)
    meta.value = data
    document.title = `${data.title} · CloudAlbum 分享`
    setMetaTag('og:title', data.title)
    setMetaTag('og:description', `${data.ownerName} 分享的 ${data.itemCount} 张照片`)
    unlocked.value = Boolean(shareSession.get(token.value)) || !data.requiresPassword
    if (!unlocked.value) {
      return
    }
    await loadItems(true)
  } catch (error) {
    const apiError = error instanceof ApiError ? error : null
    errorStatus.value = apiError?.status ?? null
    errorText.value = apiError?.message ?? '分享加载失败'
  } finally {
    loading.value = false
  }
}

async function loadItems(reset = false): Promise<void> {
  if (loadingItems.value) return
  loadingItems.value = true
  try {
    if (reset) {
      items.value = []
      cursor.value = null
      hasMore.value = true
    }
    const page = await visitorApi.items(token.value, { cursor: cursor.value ?? undefined, limit: 60 })
    items.value = reset ? page.items : [...items.value, ...page.items]
    cursor.value = page.nextCursor
    hasMore.value = page.hasMore
  } catch (error) {
    const apiError = error instanceof ApiError ? error : null
    if (apiError?.status === 401) {
      shareSession.clear(token.value)
      unlocked.value = false
      errorText.value = '密码会话已过期，请重新解锁。'
    } else if (apiError?.status === 410) {
      errorStatus.value = 410
      errorText.value = apiError.message
    } else {
      ElMessage.error(apiError?.message ?? '加载分享条目失败')
    }
  } finally {
    loadingItems.value = false
  }
}

async function unlock(): Promise<void> {
  if (!password.value) {
    unlockError.value = '请输入访问密码'
    return
  }
  unlocking.value = true
  unlockError.value = ''
  try {
    const result = await visitorApi.unlock(token.value, password.value)
    applyShareSession(token.value, result.shareSession)
    unlocked.value = true
    password.value = ''
    await loadItems(true)
  } catch (error) {
    const apiError = error instanceof ApiError ? error : null
    const data = apiError?.data as { remainingAttempts?: number } | undefined
    attemptsLeft.value = data?.remainingAttempts ?? null
    if (apiError?.status === 429) {
      unlockError.value = '尝试次数过多，请稍后再试。'
    } else if (apiError?.status === 410) {
      errorStatus.value = 410
      unlockError.value = apiError.message
    } else {
      unlockError.value = apiError?.message ?? '密码错误'
    }
  } finally {
    unlocking.value = false
  }
}

async function loadMore(): Promise<void> {
  if (hasMore.value && !loadingItems.value) await loadItems(false)
}

function openLightbox(index: number): void {
  if (meta.value?.watermark) {
    // 服务端已合成水印，前端仅展示提示
  }
  lightbox.value = index
}

function closeLightbox(): void {
  lightbox.value = -1
}

function prev(): void {
  if (lightbox.value > 0) lightbox.value -= 1
}

function next(): void {
  if (lightbox.value < items.value.length - 1) lightbox.value += 1
}

function download(item: TimelineItem): void {
  if (!meta.value?.allowDownload) return
  const anchor = document.createElement('a')
  anchor.href = withShareSession(visitorApi.downloadUrl(token.value, item.id))
  anchor.download = `share-${item.id}`
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
}

function onKeydown(event: KeyboardEvent): void {
  if (lightbox.value < 0) return
  if (event.key === 'ArrowLeft') prev()
  else if (event.key === 'ArrowRight') next()
  else if (event.key === 'Escape') closeLightbox()
}

watch(token, () => void loadMeta())

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  void loadMeta()
})

onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div class="share-gallery" @contextmenu.prevent>
    <div v-if="loading" class="share-loading">
      <SkeletonGrid :rows="12" />
    </div>

    <div v-else-if="errorStatus === 404 || errorStatus === 410" class="share-state">
      <EmptyState
        :title="errorStatus === 410 ? '分享已失效' : '分享不存在'"
        :description="errorText || '链接可能已被吊销、过期或删除。'"
        icon="🔒"
      />
    </div>

    <template v-else-if="meta">
      <header class="share-title-block">
        <h1>{{ meta.title }}</h1>
        <p class="share-sub">
          {{ meta.ownerName }} 分享 · {{ meta.itemCount }} 项
          <el-tag v-if="meta.watermark" size="small" effect="dark">水印</el-tag>
          <el-tag v-if="meta.allowDownload" size="small" type="success" effect="dark">可下载</el-tag>
          <el-tag v-else size="small" type="info" effect="dark">禁止下载</el-tag>
          <el-tag v-if="meta.expiresAt" size="small" type="warning" effect="dark">有效期至 {{ formatDate(meta.expiresAt, true) }}</el-tag>
        </p>
      </header>

      <section v-if="needsUnlock" class="password-gate ca-card">
        <div class="lock-icon"><el-icon :size="28"><Lock /></el-icon></div>
        <h2>需要访问密码</h2>
        <p class="ca-muted">该分享受密码保护，请输入分享者提供的 4–32 位密码。</p>
        <el-input
          v-model="password"
          type="password"
          show-password
          size="large"
          placeholder="访问密码"
          @keyup.enter="unlock"
        />
        <el-alert v-if="unlockError" class="gate-error" type="error" :closable="false" show-icon :title="unlockError" />
        <p v-if="attemptsLeft != null" class="ca-muted attempts">剩余尝试次数：{{ attemptsLeft }}</p>
        <el-button type="primary" size="large" :loading="unlocking" @click="unlock">解锁相册</el-button>
      </section>

      <section v-else-if="!items.length && !loadingItems" class="share-state">
        <EmptyState title="分享中没有照片" description="分享者可能尚未添加条目。" icon="🖼️" />
      </section>

      <template v-else>
        <div class="share-grid">
          <button
            v-for="(item, index) in items"
            :key="item.id"
            type="button"
            class="share-card"
            @click="openLightbox(index)"
          >
            <LazyImage
              :src="withShareSession(visitorApi.thumbUrl(token, item.id, 'm'))"
              :alt="`分享照片 ${index + 1}`"
              :ratio="aspectRatio(item.w, item.h)"
            />
            <span v-if="item.type === 'video'" class="video-badge">▶ {{ formatDuration(item.videoMs) }}</span>
          </button>
        </div>
        <div class="share-more">
          <el-button v-if="hasMore" text :loading="loadingItems" @click="loadMore">加载更多</el-button>
          <span v-else class="ca-muted">已加载全部条目</span>
        </div>
      </template>
    </template>

    <div v-else class="share-state">
      <EmptyState title="分享加载失败" :description="errorText || '请稍后重试'" icon="⚠️" :error="errorText">
        <el-button :icon="Refresh" @click="loadMeta">重试</el-button>
      </EmptyState>
    </div>

    <div v-if="currentItem" class="lightbox" role="dialog" aria-modal="true" aria-label="分享照片查看器">
      <button type="button" class="lightbox-backdrop" aria-label="关闭" @click="closeLightbox" />
      <div class="lightbox-toolbar">
        <span>{{ lightbox + 1 }} / {{ items.length }}</span>
        <div class="spacer" />
        <el-button v-if="meta?.allowDownload" text :icon="Download" @click="download(currentItem)">下载</el-button>
        <el-button text @click="closeLightbox">关闭</el-button>
      </div>
      <div class="lightbox-canvas">
        <video v-if="currentItem.type === 'video'" :src="currentImage" controls class="lightbox-media" />
        <img v-else :src="currentImage" alt="分享照片" class="lightbox-media" draggable="false" />
        <button v-if="lightbox > 0" type="button" class="lb-arrow left" aria-label="上一张" @click="prev">
          <el-icon><ArrowLeft /></el-icon>
        </button>
        <button v-if="lightbox < items.length - 1" type="button" class="lb-arrow right" aria-label="下一张" @click="next">
          <el-icon><ArrowRight /></el-icon>
        </button>
      </div>
      <p v-if="meta?.watermark" class="lightbox-note">图片含服务端水印</p>
    </div>
  </div>
</template>

<style scoped>
.share-gallery {
  min-height: 320px;
}
.share-loading {
  background: rgba(255, 255, 255, 0.04);
  border-radius: 14px;
  padding: 16px;
}
.share-state {
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 16px;
  padding: 10px;
}
.share-state :deep(.ca-empty) {
  color: #e5e7eb;
}
.share-state :deep(.ca-muted) {
  color: #94a3b8;
}
.share-title-block {
  margin-bottom: 22px;
}
.share-title-block h1 {
  margin: 0 0 6px;
  font-size: 24px;
  font-weight: 800;
}
.share-sub {
  margin: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #94a3b8;
}
.password-gate {
  max-width: 420px;
  margin: 40px auto;
  text-align: center;
  background: rgba(255, 255, 255, 0.05);
  border-color: rgba(255, 255, 255, 0.1);
  color: #e5e7eb;
}
.lock-icon {
  width: 58px;
  height: 58px;
  margin: 0 auto 12px;
  border-radius: 50%;
  background: rgba(99, 102, 241, 0.18);
  color: #a5b4fc;
  display: grid;
  place-items: center;
}
.password-gate h2 {
  margin: 0 0 6px;
  font-size: 18px;
}
.password-gate .ca-muted {
  color: #94a3b8;
  font-size: 12px;
  margin: 0 0 16px;
}
.gate-error {
  margin-top: 12px;
}
.attempts {
  margin-top: 8px !important;
}
.password-gate :deep(.el-button) {
  width: 100%;
  margin-top: 16px;
}
.share-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 10px;
}
.share-card {
  border: 0;
  padding: 0;
  border-radius: 10px;
  overflow: hidden;
  background: #1e293b;
  cursor: zoom-in;
  position: relative;
  opacity: 0.92;
  transition: opacity 0.16s ease, transform 0.16s ease;
}
.share-card:hover,
.share-card:focus-visible {
  opacity: 1;
  transform: translateY(-2px);
}
.video-badge {
  position: absolute;
  left: 8px;
  bottom: 8px;
  padding: 2px 7px;
  border-radius: 999px;
  background: rgba(0, 0, 0, 0.6);
  color: #fff;
  font-size: 10px;
}
.share-more {
  display: grid;
  place-items: center;
  padding: 20px 0 10px;
  color: #94a3b8;
}
.lightbox {
  position: fixed;
  inset: 0;
  z-index: 100;
  display: flex;
  flex-direction: column;
  background: rgba(3, 7, 18, 0.94);
}
.lightbox-backdrop {
  position: absolute;
  inset: 0;
  border: 0;
  background: transparent;
  cursor: zoom-out;
}
.lightbox-toolbar {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 16px;
  color: #e5e7eb;
  font-size: 12px;
}
.lightbox-toolbar :deep(.el-button) {
  color: #e5e7eb;
}
.spacer {
  flex: 1;
}
.lightbox-canvas {
  position: relative;
  z-index: 2;
  flex: 1;
  display: grid;
  place-items: center;
  min-height: 0;
  padding: 0 12px;
}
.lightbox-media {
  max-width: 100%;
  max-height: 82vh;
  object-fit: contain;
  user-select: none;
}
.lb-arrow {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  width: 46px;
  height: 70px;
  border: 0;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  cursor: pointer;
  display: grid;
  place-items: center;
  font-size: 20px;
}
.lb-arrow.left {
  left: 14px;
}
.lb-arrow.right {
  right: 14px;
}
.lightbox-note {
  position: relative;
  z-index: 2;
  text-align: center;
  color: #64748b;
  font-size: 10px;
  padding: 6px;
}
@media (max-width: 767px) {
  .share-grid {
    grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
    gap: 6px;
  }
  .share-title-block h1 {
    font-size: 19px;
  }
}
</style>