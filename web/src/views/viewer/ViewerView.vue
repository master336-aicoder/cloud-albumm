<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowLeft,
  ArrowRight,
  ChatDotRound,
  Download,
  Edit,
  FullScreen,
  InfoFilled,
  Star,
  StarFilled,
  ZoomIn,
  ZoomOut
} from '@element-plus/icons-vue'
import type { AssetDetail, CommentItem } from '@/api/types'
import { assetApi, commentApi, reactionApi } from '@/api/modules/library'
import { withToken } from '@/api/token'
import { downloadFile } from '@/api/http'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { useAssetStore } from '@/stores/ui'
import { useAuthStore } from '@/stores/auth'
import { clamp, formatBytes, formatDate, formatDateTime, shotSummary } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'

const route = useRoute()
const router = useRouter()
const assets = useAssetStore()
const auth = useAuthStore()

const detail = ref<AssetDetail | null>(null)
const loading = ref(true)
const failed = ref(false)
const errorText = ref('')
const scale = ref(1)
const tinyMedia = ref(false)
const infoOpen = ref(true)
const imageLoaded = ref(false)
const useOriginal = ref(false)
const editing = ref(false)
const saving = ref(false)
const editForm = ref({ description: '', takenAt: '' })
const comments = ref<CommentItem[]>([])
const commentText = ref('')
const commentsPending = ref(false)
const commentsLoading = ref(false)
const reaction = ref({ liked: false, count: 0 })
const canvasRef = ref<HTMLElement | null>(null)
const imageRef = ref<HTMLImageElement | null>(null)
const filmstripRef = ref<HTMLElement | null>(null)

const pointers = new Map<number, { x: number; y: number; startX: number; startY: number }>()
let pinchDistance = 0
let pinchScale = 1

const assetId = computed(() => Number(route.params.id))
const list = computed(() => assets.viewerItems)
const currentIndex = computed(() => list.value.findIndex((item) => item.id === assetId.value))
const contentUrl = computed(() => withToken(detail.value?.links?.content ?? `/api/v1/assets/${assetId.value}/content`))
const thumbUrl = computed(() =>
  withToken(detail.value?.links?.thumbM ?? detail.value?.links?.thumbS ?? `/api/v1/assets/${assetId.value}/thumb?size=m`)
)
const downloadUrl = computed(() => detail.value?.links?.download ?? `/api/v1/assets/${assetId.value}/download`)
const mainSrc = computed(() => (useOriginal.value ? contentUrl.value : thumbUrl.value))
const isVideo = computed(() => Boolean(detail.value?.mime?.startsWith('video/')))
const canPrev = computed(() => currentIndex.value > 0)
const canNext = computed(() => currentIndex.value >= 0 && currentIndex.value < list.value.length - 1)
const showFilmstrip = computed(() => list.value.length > 1)

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  errorText.value = ''
  detail.value = null
  scale.value = 1
  imageLoaded.value = false
  tinyMedia.value = false
  useOriginal.value = false
  commentsPending.value = false
  comments.value = []
  reaction.value = { liked: false, count: 0 }
  try {
    const data = await assetApi.detail(assetId.value)
    detail.value = data
    reaction.value = { liked: false, count: data.counts?.likes ?? 0 }
    editForm.value = {
      description: data.description ?? '',
      takenAt: data.takenAt ?? ''
    }
    await ensureViewerList(data.libraryId, data.id)
    prefetchNeighbors()
    void loadComments()
  } catch (error) {
    failed.value = true
    errorText.value = errorMessage(error, '资产不可用')
  } finally {
    loading.value = false
  }
}

async function ensureViewerList(libraryId: number | undefined, id: number): Promise<void> {
  // 直接访问/刷新查看器时内存中的 viewerItems 为空，补全当前库资产列表以支持上一张/下一张
  if (list.value.length && currentIndex.value >= 0) return
  if (!libraryId) return
  try {
    const page = await assetApi.list({ libraryId, size: 200, sort: 'taken_desc' })
    if (page.items.length) {
      assets.setViewer(page.items, id)
    }
  } catch {
    // 补全失败时保持单图模式，按钮将显示为禁用
  }
}

function prefetchNeighbors(): void {
  if (!list.value.length || currentIndex.value < 0) return
  for (let offset = -3; offset <= 3; offset++) {
    if (offset === 0) continue
    const target = list.value[currentIndex.value + offset]
    if (!target) continue
    const image = new Image()
    image.src = withToken(target.th)
  }
}

function goTo(index: number): void {
  const target = list.value[index]
  if (!target) return
  void router.replace({ name: 'viewer', params: { id: target.id } })
}

function prev(): void {
  if (canPrev.value) goTo(currentIndex.value - 1)
}

function next(): void {
  if (canNext.value) goTo(currentIndex.value + 1)
}

function back(): void {
  if (window.history.length > 1) router.back()
  else void router.push('/')
}

function setScale(value: number): void {
  scale.value = clamp(value, 0.5, 8)
}

function zoomIn(): void {
  setScale(scale.value * 1.25)
}

function zoomOut(): void {
  setScale(scale.value / 1.25)
}

function fit(): void {
  setScale(1)
}

function actualSize(): void {
  setScale(1)
  useOriginal.value = true
  window.setTimeout(() => setScale(1), 0)
}

function toggleOriginal(): void {
  useOriginal.value = !useOriginal.value
}

function toggleFullscreen(): void {
  if (document.fullscreenElement) {
    void document.exitFullscreen()
  } else {
    void canvasRef.value?.requestFullscreen?.()
  }
}

function download(): void {
  if (!detail.value) return
  downloadFile(downloadUrl.value, detail.value.fileName)
}

function onWheel(event: WheelEvent): void {
  setScale(scale.value * (event.deltaY < 0 ? 1.12 : 0.9))
}

function onDoubleClick(): void {
  if (scale.value > 1.05) fit()
  else {
    setScale(2)
    useOriginal.value = true
  }
}

function onPointerDown(event: PointerEvent): void {
  const target = event.target as HTMLElement | null
  // 交互控件（翻页箭头、缩放条、按钮等）不启动画布手势，
  // 否则 pointer capture 会把 click 重定向到画布，按钮点击失效。
  if (target?.closest('button, a, input, textarea, select, .zoom-bar, .tiny-hint')) return
  pointers.set(event.pointerId, {
    x: event.clientX,
    y: event.clientY,
    startX: event.clientX,
    startY: event.clientY
  })
  if (pointers.size === 2) {
    const [a, b] = Array.from(pointers.values())
    pinchDistance = Math.hypot(a.x - b.x, a.y - b.y)
    pinchScale = scale.value
  }
}

function onPointerMove(event: PointerEvent): void {
  const point = pointers.get(event.pointerId)
  if (!point) return
  point.x = event.clientX
  point.y = event.clientY
  if (pointers.size === 2 && pinchDistance > 0) {
    const [a, b] = Array.from(pointers.values())
    const distance = Math.hypot(a.x - b.x, a.y - b.y)
    setScale(pinchScale * (distance / pinchDistance))
  }
}

function onPointerUp(event: PointerEvent): void {
  const start = pointers.get(event.pointerId)
  pointers.delete(event.pointerId)
  if (pointers.size === 0) {
    pinchDistance = 0
    if (start && scale.value <= 1.05) {
      const delta = event.clientX - start.startX
      if (Math.abs(delta) > 80) {
        if (delta > 0) prev()
        else next()
      }
    }
  }
}

async function toggleFavorite(): Promise<void> {
  if (!detail.value) return
  const nextValue = !(detail.value.myState?.favorite ?? false)
  try {
    await assetApi.favorite(assetId.value, nextValue)
    detail.value.myState = { ...(detail.value.myState ?? { favorite: false }), favorite: nextValue }
    ElMessage.success(nextValue ? '已加入收藏' : '已取消收藏')
  } catch (error) {
    if (isContractPending(error)) {
      ElMessage.warning(contractHint(error, '§7.4 API-ORG-09') ?? '收藏接口尚未上线')
    } else {
      ElMessage.error(errorMessage(error))
    }
  }
}

async function toggleLike(): Promise<void> {
  const nextLiked = !reaction.value.liked
  try {
    const state = await reactionApi.like(assetId.value, nextLiked)
    reaction.value = { liked: state.liked ?? nextLiked, count: state.count ?? reaction.value.count }
  } catch (error) {
    if (isContractPending(error)) {
      ElMessage.warning(contractHint(error, '§7.4 API-ORG-12') ?? '点赞接口尚未上线')
    } else {
      ElMessage.error(errorMessage(error))
    }
  }
}

async function loadComments(): Promise<void> {
  commentsLoading.value = true
  try {
    const page = await commentApi.list(assetId.value, { page: 1, size: 50 })
    comments.value = page.items
  } catch (error) {
    if (isContractPending(error)) commentsPending.value = true
  } finally {
    commentsLoading.value = false
  }
}

async function addComment(): Promise<void> {
  const content = commentText.value.trim()
  if (!content) return
  try {
    const created = await commentApi.create(assetId.value, content)
    comments.value = [created, ...comments.value]
    commentText.value = ''
    if (detail.value?.counts) detail.value.counts.comments += 1
  } catch (error) {
    if (isContractPending(error)) {
      ElMessage.warning(contractHint(error, '§7.4 API-ORG-10/11') ?? '评论接口尚未上线')
    } else {
      ElMessage.error(errorMessage(error))
    }
  }
}

function openEdit(): void {
  if (!detail.value) return
  editForm.value = { description: detail.value.description ?? '', takenAt: detail.value.takenAt ?? '' }
  editing.value = true
}

async function saveEdit(): Promise<void> {
  saving.value = true
  try {
    const updated = await assetApi.update(assetId.value, {
      description: editForm.value.description || undefined,
      takenAt: editForm.value.takenAt ? new Date(editForm.value.takenAt).toISOString() : undefined
    })
    detail.value = updated
    ElMessage.success('元数据已保存（仅索引层）')
    editing.value = false
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

function onImageLoaded(event: Event): void {
  const img = event.target as HTMLImageElement
  tinyMedia.value = img.naturalWidth > 0 && (img.naturalWidth < 32 || img.naturalHeight < 32)
  imageLoaded.value = true
}

function onImageError(): void {
  if (!useOriginal.value) {
    failed.value = true
  } else {
    useOriginal.value = false
    imageLoaded.value = false
  }
}

function activeThumbVisible(): void {
  void nextTick(() => {
    const active = filmstripRef.value?.querySelector<HTMLElement>('[data-active="true"]')
    active?.scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'center' })
  })
}

function onKeydown(event: KeyboardEvent): void {
  if (editing.value) return
  const target = event.target as HTMLElement | null
  if (target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.isContentEditable)) {
    return
  }
  const key = event.key.toLowerCase()
  if (key === 'arrowleft') {
    event.preventDefault()
    prev()
  } else if (key === 'arrowright') {
    event.preventDefault()
    next()
  } else if (key === 'escape') {
    back()
  } else if (key === '+' || key === '=') {
    zoomIn()
  } else if (key === '-') {
    zoomOut()
  } else if (key === 'f') {
    toggleFullscreen()
  } else if (key === 'i') {
    infoOpen.value = !infoOpen.value
  } else if (key === 'd' && auth.can('DOWNLOAD')) {
    download()
  } else if (key === '0') {
    fit()
  }
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('pointerup', onPointerUp)
  window.addEventListener('pointercancel', onPointerUp)
  void load()
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('pointerup', onPointerUp)
  window.removeEventListener('pointercancel', onPointerUp)
  if (document.fullscreenElement) void document.exitFullscreen()
})

watch(assetId, () => {
  void load()
  activeThumbVisible()
})

watch(currentIndex, () => activeThumbVisible())
</script>

<template>
  <div class="viewer-page">
    <header class="viewer-toolbar">
      <el-button text :icon="ArrowLeft" @click="back">返回</el-button>
      <div class="file-block">
        <span class="file-name">{{ detail?.fileName ?? '资产详情' }}</span>
        <small v-if="currentIndex >= 0">{{ currentIndex + 1 }} / {{ list.length }}</small>
      </div>
      <div class="spacer" />
      <el-button
        v-if="detail"
        text
        :icon="detail.myState?.favorite ? StarFilled : Star"
        :class="{ 'is-fav': detail.myState?.favorite }"
        @click="toggleFavorite"
      >{{ detail.myState?.favorite ? '已收藏' : '收藏' }}</el-button>
      <el-button v-if="auth.can('DOWNLOAD')" text :icon="Download" @click="download">下载</el-button>
      <el-button text :icon="InfoFilled" @click="infoOpen = !infoOpen">信息</el-button>
      <el-button text :icon="Edit" @click="openEdit">编辑</el-button>
      <el-button text :icon="FullScreen" @click="toggleFullscreen">全屏</el-button>
    </header>

    <div class="viewer-body" :class="{ 'info-hidden': !infoOpen }">
      <section
        ref="canvasRef"
        class="canvas"
        tabindex="0"
        @wheel.prevent="onWheel"
        @dblclick="onDoubleClick"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
      >
        <div v-if="loading" class="canvas-state">
          <el-skeleton :rows="6" animated />
        </div>
        <div v-else-if="failed || !detail" class="canvas-state">
          <EmptyState title="资产不可用" :description="errorText || '可能已被删除，或存储后端暂时不可达。'" icon="⚠️">
            <el-button @click="load">重试</el-button>
          </EmptyState>
        </div>
        <video
          v-else-if="isVideo"
          :src="contentUrl"
          controls
          preload="metadata"
          class="media video"
          playsinline
        />
        <img
          v-else
          ref="imageRef"
          :key="mainSrc"
          :src="mainSrc"
          :alt="detail.fileName"
          class="media"
          :class="{ tiny: tinyMedia }"
          :style="{ transform: `scale(${scale})` }"
          draggable="false"
          @load="onImageLoaded"
          @error="onImageError"
        />

        <div v-if="tinyMedia" class="tiny-hint" role="status">
          原图 {{ detail?.width ?? '?' }}×{{ detail?.height ?? '?' }}，已放大预览
        </div>

        <div v-if="detail" class="zoom-bar" role="toolbar" aria-label="缩放">
          <el-button text circle size="small" :icon="ZoomOut" aria-label="缩小" @click="zoomOut" />
          <button type="button" class="zoom-value" @click="fit">{{ Math.round(scale * 100) }}%</button>
          <el-button text circle size="small" :icon="ZoomIn" aria-label="放大" @click="zoomIn" />
          <el-button text size="small" @click="fit">适应</el-button>
          <el-button text size="small" @click="actualSize">1:1</el-button>
          <el-button text size="small" :type="useOriginal ? 'primary' : 'default'" @click="toggleOriginal">
            {{ useOriginal ? '原图' : '缩略图' }}
          </el-button>
        </div>

        <button type="button" class="nav-arrow left" :disabled="!canPrev" aria-label="上一张" @click.stop="prev">
          <el-icon><ArrowLeft /></el-icon>
        </button>
        <button type="button" class="nav-arrow right" :disabled="!canNext" aria-label="下一张" @click.stop="next">
          <el-icon><ArrowRight /></el-icon>
        </button>
      </section>

      <aside v-show="infoOpen" class="info-panel">
        <div v-if="detail" class="info-content">
          <div class="info-head">
            <h2>{{ detail.fileName }}</h2>
            <el-tag size="small" effect="dark">{{ detail.mime }}</el-tag>
          </div>
          <div class="meta-grid">
            <div><span>拍摄时间</span><b>{{ formatDate(detail.takenAt, true) }}</b></div>
            <div><span>尺寸</span><b>{{ detail.width ?? '—' }} × {{ detail.height ?? '—' }}</b></div>
            <div><span>大小</span><b>{{ formatBytes(detail.sizeBytes) }}</b></div>
            <div><span>变体</span><b>{{ detail.variants?.map((v) => v.size).join(' / ') || '生成中' }}</b></div>
          </div>

          <h3>拍摄参数</h3>
          <div class="meta-grid">
            <div><span>相机</span><b>{{ shotSummary(detail.camera) }}</b></div>
            <div><span>镜头</span><b>{{ detail.camera?.lens ?? '—' }}</b></div>
            <div><span>光圈 / 快门</span><b>{{ detail.camera?.apertureF ? `f/${detail.camera.apertureF}` : '—' }} · {{ detail.camera?.exposureTime ?? '—' }}</b></div>
            <div><span>ISO</span><b>{{ detail.camera?.iso ?? '—' }}</b></div>
            <div><span>地点</span><b>{{ detail.gps?.city ?? '未记录' }}{{ detail.gps?.country ? ` · ${detail.gps.country}` : '' }}</b></div>
            <div v-if="detail.gps?.lat != null"><span>坐标</span><b>{{ detail.gps.lat }}, {{ detail.gps.lon }}</b></div>
          </div>

          <template v-if="detail.tags?.length">
            <h3>标签</h3>
            <div class="chips">
              <el-tag v-for="tag in detail.tags" :key="tag" size="small">{{ tag }}</el-tag>
            </div>
          </template>
          <template v-if="detail.albums?.length">
            <h3>所属相册</h3>
            <div class="chips">
              <el-tag v-for="album in detail.albums" :key="album" size="small" type="info">{{ album }}</el-tag>
            </div>
          </template>

          <h3>描述</h3>
          <p class="description">{{ detail.description || '暂无描述。点击右上角「编辑」补充。' }}</p>

          <div class="social-row">
            <el-button :type="reaction.liked ? 'primary' : 'default'" size="small" @click="toggleLike">
              👍 {{ reaction.count }}
            </el-button>
            <span class="ca-muted">{{ detail.counts?.comments ?? comments.length }} 条评论</span>
            <div class="spacer" />
            <el-button link size="small" @click="loadComments">刷新评论</el-button>
          </div>

          <el-alert
            v-if="commentsPending"
            class="comments-alert"
            type="warning"
            :closable="false"
            show-icon
            title="评论接口待接入（doc/11 §7.4）"
          />
          <div v-else class="comments">
            <div class="comment-input">
              <el-input v-model="commentText" placeholder="写一条评论…" maxlength="1024" @keyup.enter="addComment" />
              <el-button type="primary" size="small" @click="addComment">发送</el-button>
            </div>
            <ul v-loading="commentsLoading" class="comment-list">
              <li v-for="comment in comments" :key="comment.id">
                <div class="comment-head"><b>{{ comment.userName }}</b><span>{{ formatDateTime(comment.createdAt) }}</span></div>
                <p>{{ comment.content }}</p>
              </li>
              <li v-if="!comments.length && !commentsLoading" class="ca-muted empty-comments">还没有评论</li>
            </ul>
          </div>
        </div>
      </aside>
    </div>

    <div v-if="showFilmstrip" ref="filmstripRef" class="filmstrip" role="listbox" aria-label="胶片">
      <button
        v-for="(item, index) in list"
        :key="item.id"
        type="button"
        class="film-item"
        :data-active="item.id === assetId"
        :aria-selected="item.id === assetId"
        role="option"
        @click="goTo(index)"
      >
        <img :src="withToken(item.th)" :alt="`第 ${index + 1} 张`" loading="lazy" />
      </button>
    </div>

    <el-dialog v-model="editing" title="编辑元数据" width="520px">
      <el-form label-position="top">
        <el-form-item label="描述">
          <el-input v-model="editForm.description" type="textarea" :rows="4" maxlength="2048" show-word-limit />
        </el-form-item>
        <el-form-item label="拍摄时间">
          <el-date-picker
            v-model="editForm.takenAt"
            type="datetime"
            placeholder="选择拍摄时间"
            style="width: 100%"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
          />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon title="仅修改索引层元数据，原件与 EXIF 不会被改写。" />
      </el-form>
      <template #footer>
        <el-button @click="editing = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.viewer-page {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  background: #0b1020;
  color: #e5e7eb;
}
.viewer-toolbar {
  height: 56px;
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 0 14px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  flex-shrink: 0;
}
.viewer-toolbar :deep(.el-button) {
  color: #e5e7eb;
}
.viewer-toolbar :deep(.el-button.is-fav) {
  color: #fbbf24;
}
.file-block {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
  min-width: 0;
}
.file-name {
  font-size: 13px;
  color: #cbd5e1;
  max-width: 42vw;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.file-block small {
  font-size: 10px;
  color: #64748b;
}
.spacer {
  flex: 1;
}
.viewer-body {
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 350px;
  min-height: 0;
}
.viewer-body.info-hidden {
  grid-template-columns: minmax(0, 1fr);
}
.canvas {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 420px;
  background: #050814;
  overflow: hidden;
  touch-action: pan-y;
  user-select: none;
  outline: none;
}
.canvas-state {
  padding: 40px;
  width: min(520px, 90%);
}
.media {
  max-width: 100%;
  max-height: calc(100vh - 210px);
  object-fit: contain;
  transition: transform 0.12s ease;
  transform-origin: center center;
  will-change: transform;
}
.media.video {
  width: min(100%, 1000px);
  max-height: calc(100vh - 220px);
  background: #000;
}
.media.tiny {
  width: auto;
  height: auto;
  min-width: 160px;
  min-height: 160px;
  max-width: min(60vw, 480px);
  max-height: min(60vh, 480px);
  image-rendering: pixelated;
  background: repeating-conic-gradient(#1f2937 0 25%, #111827 0 50%) 0 0 / 16px 16px;
}
.tiny-hint {
  position: absolute;
  top: 12px;
  left: 50%;
  transform: translateX(-50%);
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.72);
  color: #cbd5e1;
  font-size: 11px;
  pointer-events: none;
}
.zoom-bar {
  position: absolute;
  right: 16px;
  bottom: 16px;
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 4px 6px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.72);
  backdrop-filter: blur(8px);
}
.zoom-bar :deep(.el-button) {
  color: #e5e7eb;
}
.zoom-value {
  min-width: 48px;
  border: 0;
  background: transparent;
  color: #e5e7eb;
  font-size: 11px;
  cursor: pointer;
}
.nav-arrow {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  width: 44px;
  height: 64px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  border-radius: 10px;
  background: rgba(30, 41, 59, 0.72);
  backdrop-filter: blur(6px);
  color: #f8fafc;
  cursor: pointer;
  display: grid;
  place-items: center;
  font-size: 20px;
  opacity: 0.7;
  transition: opacity 0.16s ease;
}
.canvas:hover .nav-arrow,
.nav-arrow:focus-visible {
  opacity: 1;
}
.nav-arrow:disabled {
  opacity: 0.35;
  cursor: default;
  pointer-events: none;
}
.nav-arrow.left {
  left: 12px;
}
.nav-arrow.right {
  right: 12px;
}
.info-panel {
  background: #111827;
  border-left: 1px solid rgba(255, 255, 255, 0.08);
  overflow-y: auto;
  min-height: 0;
}
.info-content {
  padding: 18px;
}
.info-head {
  display: flex;
  align-items: center;
  gap: 8px;
  justify-content: space-between;
}
.info-head h2 {
  margin: 0;
  font-size: 15px;
  word-break: break-all;
}
.info-panel h3 {
  font-size: 12px;
  color: #94a3b8;
  margin: 18px 0 8px;
  text-transform: uppercase;
  letter-spacing: 0.4px;
}
.meta-grid {
  display: flex;
  flex-direction: column;
  gap: 0;
}
.meta-grid > div {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 0;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.08);
  font-size: 12px;
  color: #94a3b8;
}
.meta-grid b {
  color: #e5e7eb;
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}
.chips {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.description {
  font-size: 12px;
  color: #cbd5e1;
  line-height: 1.7;
  margin: 0;
  white-space: pre-wrap;
}
.social-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 18px 0 10px;
  font-size: 12px;
}
.comments-alert {
  margin-top: 6px;
}
.comment-input {
  display: flex;
  gap: 6px;
}
.comment-list {
  list-style: none;
  margin: 10px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.comment-list li {
  background: rgba(255, 255, 255, 0.04);
  border-radius: 8px;
  padding: 8px 10px;
}
.comment-head {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: #94a3b8;
}
.comment-head b {
  color: #e5e7eb;
}
.comment-list p {
  margin: 4px 0 0;
  font-size: 12px;
  color: #d1d5db;
  white-space: pre-wrap;
  word-break: break-word;
}
.empty-comments {
  background: transparent;
  text-align: center;
  font-size: 12px;
}
.filmstrip {
  display: flex;
  gap: 6px;
  padding: 8px 12px;
  overflow-x: auto;
  background: #080d1a;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  flex-shrink: 0;
}
.film-item {
  border: 2px solid transparent;
  border-radius: 6px;
  padding: 0;
  background: transparent;
  cursor: pointer;
  flex-shrink: 0;
  opacity: 0.55;
}
.film-item[data-active='true'] {
  border-color: var(--ca-brand);
  opacity: 1;
}
.film-item img {
  width: 64px;
  height: 48px;
  object-fit: cover;
  border-radius: 4px;
  display: block;
}
@media (max-width: 1000px) {
  .viewer-body {
    grid-template-columns: 1fr;
  }
  .info-panel {
    border-left: 0;
    border-top: 1px solid rgba(255, 255, 255, 0.08);
    max-height: 44vh;
  }
  .viewer-body :deep(.info-panel) {
    display: block;
  }
  .file-name {
    max-width: 30vw;
  }
  .nav-arrow {
    opacity: 1;
  }
  .viewer-toolbar :deep(.el-button span) {
    display: none;
  }
}
@media (max-width: 767px) {
  .viewer-toolbar {
    padding: 0 6px;
  }
  .media {
    max-height: 56vh;
  }
  .zoom-bar {
    right: 8px;
    bottom: 8px;
  }
  .film-item img {
    width: 54px;
    height: 42px;
  }
}
</style>