<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import type { ClusterCell, MapAsset, MapPack } from '@/api/modules/geo'
import { geoApi } from '@/api/modules/geo'
import { withToken } from '@/api/token'
import { useLibraryStore } from '@/stores/library'
import { errorMessage } from '@/utils/error'
import EmptyState from '@/components/common/EmptyState.vue'

const router = useRouter()
const library = useLibraryStore()

const libraryId = ref<number | undefined>(undefined)
const zoom = ref(8)
const clusters = ref<ClusterCell[]>([])
const packs = ref<MapPack[]>([])
const assets = ref<MapAsset[]>([])
const selectedCell = ref<string | null>(null)
const loading = ref(false)

const VIEW_W = 960
const VIEW_H = 480

const total = computed(() => clusters.value.reduce((sum, cluster) => sum + cluster.count, 0))
const maxCount = computed(() => Math.max(1, ...clusters.value.map((cluster) => cluster.count)))

function x(lon: number): number {
  return ((lon + 180) / 360) * VIEW_W
}

function y(lat: number): number {
  return ((90 - lat) / 180) * VIEW_H
}

function radius(count: number): number {
  return 4 + Math.sqrt(count / maxCount.value) * 14
}

function thumb(id: number): string {
  return withToken(`/api/v1/assets/${id}/thumb?size=s`)
}

async function load(): Promise<void> {
  if (!libraryId.value) return
  loading.value = true
  try {
    const bbox = '-180,-90,180,90'
    clusters.value = await geoApi.clusters({ libraryId: libraryId.value, zoom: zoom.value, bbox, limit: 500 })
    selectedCell.value = null
    assets.value = []
    if (!clusters.value.length) {
      ElMessage.info('该媒体库暂无带 GPS 的资产，可先执行“地点索引”')
    }
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载地图聚合失败'))
  } finally {
    loading.value = false
  }
}

async function openCell(cell: ClusterCell): Promise<void> {
  selectedCell.value = cell.cell
  try {
    const result = await geoApi.assets({ libraryId: libraryId.value!, cell: cell.cell, limit: 200 })
    assets.value = result.items
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载地点资产失败'))
  }
}

function openAsset(id: number): void {
  void router.push({ name: 'viewer', params: { id } })
}

onMounted(async () => {
  await library.load()
  packs.value = await geoApi.packs().catch(() => [])
  libraryId.value = library.libraries[0]?.id
  await load()
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">地图</h2>
        <p class="ca-page-subtitle">
          按 GPS 网格聚合（geohash） · 本地离线渲染，不调用在线地图服务
        </p>
      </div>
      <div class="spacer" />
      <el-select v-model="libraryId" placeholder="选择媒体库" style="width: 180px" @change="load">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <div class="zoom">
        <span class="ca-muted small">缩放 {{ zoom }}</span>
        <el-slider v-model="zoom" :min="3" :max="13" :step="1" style="width: 160px" @change="load" />
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <div class="ca-stat-grid">
      <div class="ca-stat-card"><span>聚合单元</span><b>{{ clusters.length }}</b></div>
      <div class="ca-stat-card"><span>带 GPS 资产</span><b>{{ total }}</b></div>
      <div class="ca-stat-card"><span>最密集单元</span><b>{{ maxCount }}</b></div>
      <div class="ca-stat-card">
        <span>离线瓦片包</span>
        <b>{{ packs.length ? `${packs.length} 个` : '未安装' }}</b>
      </div>
    </div>

    <el-alert
      v-if="!packs.length"
      class="offline-hint"
      type="info"
      :closable="false"
      show-icon
      title="当前为离线网格视图（未安装 PMTiles 瓦片包）"
      description="聚合、缩放联动与地点资产浏览均可正常使用；安装瓦片包后将显示底图。"
    />

    <div class="map-layout">
      <section class="ca-card map-card" v-loading="loading">
        <svg class="map-svg" :viewBox="`0 0 ${VIEW_W} ${VIEW_H}`" role="img" aria-label="地点聚合图">
          <rect :width="VIEW_W" :height="VIEW_H" class="map-bg" />
          <line v-for="i in 5" :key="`h${i}`" :x1="0" :x2="VIEW_W" :y1="(VIEW_H / 6) * i" :y2="(VIEW_H / 6) * i" class="grid" />
          <line v-for="i in 11" :key="`v${i}`" :y1="0" :y2="VIEW_H" :x1="(VIEW_W / 12) * i" :x2="(VIEW_W / 12) * i" class="grid" />
          <g
            v-for="cluster in clusters"
            :key="cluster.cell"
            class="cluster"
            :class="{ active: selectedCell === cluster.cell }"
            role="button"
            :aria-label="`${cluster.city || '地点'} 附近 ${cluster.count} 张`"
            @click="openCell(cluster)"
          >
            <circle :cx="x(cluster.lon)" :cy="y(cluster.lat)" :r="radius(cluster.count)" />
            <text :x="x(cluster.lon)" :y="y(cluster.lat) + 3">{{ cluster.count }}</text>
          </g>
        </svg>
        <div class="map-legend ca-muted small">圆点大小 = 该网格内资产数量 · 点击查看地点资产</div>
      </section>

      <aside class="ca-card side-card">
        <h3 class="ca-section-title">地点列表</h3>
        <div class="cell-list">
          <button
            v-for="cluster in clusters"
            :key="cluster.cell"
            type="button"
            class="cell-item"
            :class="{ active: selectedCell === cluster.cell }"
            @click="openCell(cluster)"
          >
            <span class="cell-name">{{ cluster.city || `${cluster.lat.toFixed(2)}, ${cluster.lon.toFixed(2)}` }}</span>
            <span class="cell-count">{{ cluster.count }}</span>
          </button>
        </div>
      </aside>
    </div>

    <div v-if="selectedCell" class="ca-card assets-card">
      <h3 class="ca-section-title">
        地点资产
        <span class="ca-muted small">{{ assets.length }} 张</span>
      </h3>
      <div class="asset-grid">
        <button v-for="item in assets" :key="item.id" type="button" class="asset" @click="openAsset(item.id)">
          <img :src="thumb(item.id)" alt="" loading="lazy" />
        </button>
      </div>
    </div>

    <EmptyState
      v-if="!loading && !clusters.length"
      title="暂无带位置的照片"
      description="扫描含 EXIF GPS 的照片后，地点会自动聚合到这里；也可在任务中心执行“地点索引”。"
      icon="🗺️"
    />
  </div>
</template>

<style scoped>
.spacer {
  flex: 1;
}
.small {
  font-size: 11px;
}
.zoom {
  display: flex;
  align-items: center;
  gap: 8px;
}
.map-layout {
  display: grid;
  grid-template-columns: 1fr 240px;
  gap: 14px;
  margin-top: 14px;
}
.map-card {
  padding: 8px;
}
.map-svg {
  width: 100%;
  height: auto;
  display: block;
  background: #0f172a;
  border-radius: 8px;
}
.map-bg {
  fill: #0f172a;
}
.grid {
  stroke: rgba(148, 163, 184, 0.18);
  stroke-width: 0.5;
}
.cluster circle {
  fill: rgba(79, 70, 229, 0.75);
  stroke: rgba(255, 255, 255, 0.65);
  stroke-width: 1;
  cursor: pointer;
}
.cluster.active circle {
  fill: #22d3ee;
  stroke: #fff;
}
.cluster text {
  fill: #fff;
  font-size: 9px;
  text-anchor: middle;
  pointer-events: none;
}
.map-legend {
  padding: 6px 8px 2px;
}
.side-card {
  padding: 12px;
  max-height: 520px;
  overflow: auto;
}
.cell-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.cell-item {
  display: flex;
  justify-content: space-between;
  border: 0;
  background: transparent;
  padding: 6px 8px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 12px;
}
.cell-item:hover,
.cell-item.active {
  background: var(--ca-brand-soft);
  color: var(--ca-brand);
}
.cell-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cell-count {
  font-weight: 700;
}
.assets-card {
  margin-top: 14px;
}
.asset-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(96px, 1fr));
  gap: 8px;
}
.asset {
  border: 0;
  padding: 0;
  border-radius: 8px;
  overflow: hidden;
  cursor: pointer;
  background: #eef0f5;
}
.asset img {
  width: 100%;
  height: 96px;
  object-fit: cover;
  display: block;
}
.offline-hint {
  margin-top: 14px;
}
@media (max-width: 900px) {
  .map-layout {
    grid-template-columns: 1fr;
  }
}
</style>