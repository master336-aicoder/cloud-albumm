<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import maplibregl from 'maplibre-gl'
import type { GeoJSONSource } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Location, Refresh } from '@element-plus/icons-vue'
import type { ClusterCell, MapAsset, MapPack } from '@/api/modules/geo'
import { geoApi } from '@/api/modules/geo'
import { withToken } from '@/api/token'
import { useLibraryStore } from '@/stores/library'
import { errorMessage } from '@/utils/error'
import { formatBytes } from '@/utils/format'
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
const packsVisible = ref(false)
const installing = ref(false)
const onlineName = ref('')
const onlineUrl = ref('')
const onlineSha = ref('')
const uploadName = ref('')
const uploadFile = ref<File | null>(null)

const VIEW_W = 960
const VIEW_H = 480

const mapEl = ref<HTMLElement | null>(null)
let map: maplibregl.Map | null = null
let moveTimer: number | undefined
const mapBbox = ref<number[]>([-180, -90, 180, 90])
const mapZoom = ref(3)

const rasterPack = computed(() =>
  packs.value.find((pack) => pack.installed && [2, 3, 4, 5].includes(pack.tileType ?? 0))
)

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

async function loadPacks(): Promise<void> {
  packs.value = await geoApi.packs().catch(() => [])
}

async function load(): Promise<void> {
  if (!libraryId.value) return
  loading.value = true
  try {
    const bbox = rasterPack.value ? mapBbox.value.join(',') : '-180,-90,180,90'
    const z = rasterPack.value ? mapZoom.value : zoom.value
    clusters.value = await geoApi.clusters({ libraryId: libraryId.value, zoom: z, bbox, limit: 500 })
    selectedCell.value = null
    assets.value = []
    renderClusters()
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

function renderClusters(): void {
  if (!map) return
  const source = map.getSource('clusters') as GeoJSONSource | undefined
  if (!source) return
  source.setData({
    type: 'FeatureCollection',
    features: clusters.value.map((cluster) => ({
      type: 'Feature' as const,
      geometry: { type: 'Point' as const, coordinates: [cluster.lon, cluster.lat] },
      properties: { cell: cluster.cell, count: cluster.count }
    }))
  } as never)
}

function destroyMap(): void {
  if (moveTimer) window.clearTimeout(moveTimer)
  map?.remove()
  map = null
}

function initMap(): void {
  const pack = rasterPack.value
  if (!pack || !mapEl.value) return
  destroyMap()
  const bbox = pack.bbox && pack.bbox.length === 4 ? pack.bbox : [-180, -90, 180, 90]
  mapBbox.value = [...bbox]
  mapZoom.value = Math.min(pack.minZoom ?? 2, pack.maxZoom ?? 6)
  map = new maplibregl.Map({
    container: mapEl.value,
    style: {
      version: 8,
      sources: {
        base: {
          type: 'raster',
          tiles: [withToken(`/api/v1/map/tiles/${pack.name}/{z}/{x}/{y}.png`)],
          tileSize: 256,
          minzoom: pack.minZoom ?? 0,
          maxzoom: pack.maxZoom ?? 6
        }
      },
      layers: [{ id: 'base', type: 'raster', source: 'base' }]
    },
    center: [(bbox[0] + bbox[2]) / 2, (bbox[1] + bbox[3]) / 2],
    zoom: Math.min(pack.minZoom ?? 2, pack.maxZoom ?? 6),
    renderWorldCopies: false,
    maxBounds: [[bbox[0], bbox[1]], [bbox[2], bbox[3]]],
    attributionControl: false
  })
  map.on('load', () => {
    if (!map) return
    map.addSource('clusters', {
      type: 'geojson',
      data: { type: 'FeatureCollection', features: [] }
    })
    map.addLayer({
      id: 'clusters',
      type: 'circle',
      source: 'clusters',
      paint: {
        'circle-radius': ['*', ['sqrt', ['get', 'count']], 4],
        'circle-color': 'rgba(79, 70, 229, 0.8)',
        'circle-stroke-color': '#ffffff',
        'circle-stroke-width': 1.5
      }
    })
    map.on('click', 'clusters', (event) => {
      const feature = event.features?.[0]
      if (!feature) return
      const coordinates = (feature.geometry as unknown as { coordinates: [number, number] }).coordinates
      void openCell({
        cell: String(feature.properties?.cell ?? ''),
        lat: coordinates[1],
        lon: coordinates[0],
        count: Number(feature.properties?.count ?? 0),
        coverAssetId: 0
      })
    })
    renderClusters()
  })
  map.on('moveend', () => {
    if (!map) return
    const bounds = map.getBounds()
    let west = bounds.getWest()
    let east = bounds.getEast()
    if (west > east) { const t = west; west = east; east = t }
    mapBbox.value = [Math.max(-180, west), Math.max(-90, bounds.getSouth()), Math.min(180, east), Math.min(90, bounds.getNorth())]
    mapZoom.value = Math.round(map.getZoom())
    if (moveTimer) window.clearTimeout(moveTimer)
    moveTimer = window.setTimeout(() => void load(), 300)
  })
}

function onFile(event: Event): void {
  const input = event.target as HTMLInputElement
  uploadFile.value = input.files?.[0] ?? null
  if (!uploadName.value && uploadFile.value) {
    uploadName.value = uploadFile.value.name.replace(/\.pmtiles$/i, '')
  }
}

async function installOnline(): Promise<void> {
  if (!onlineName.value.trim() || !onlineUrl.value.trim()) {
    ElMessage.warning('请填写包名称与下载地址')
    return
  }
  installing.value = true
  try {
    const task = await geoApi.install(onlineName.value.trim(), onlineUrl.value.trim(), onlineSha.value.trim() || undefined)
    ElMessage.success(`下载任务已提交 #${task.taskId}，完成后点击“刷新”`)
    onlineName.value = ''
    onlineUrl.value = ''
    onlineSha.value = ''
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交安装失败'))
  } finally {
    installing.value = false
  }
}

async function uploadPack(): Promise<void> {
  if (!uploadName.value.trim() || !uploadFile.value) {
    ElMessage.warning('请填写包名称并选择 .pmtiles 文件')
    return
  }
  installing.value = true
  try {
    const pack = await geoApi.upload(uploadName.value.trim(), uploadFile.value)
    ElMessage.success(`已安装 ${pack.name}（${formatBytes(pack.sizeBytes ?? 0)}）`)
    uploadName.value = ''
    uploadFile.value = null
    await loadPacks()
    await nextTick()
    initMap()
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '上传安装失败'))
  } finally {
    installing.value = false
  }
}

async function removePack(pack: MapPack): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除瓦片包「${pack.name}」？`, '删除瓦片包', { type: 'warning' })
    await geoApi.remove(pack.name)
    ElMessage.success('已删除')
    await loadPacks()
    destroyMap()
    await load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '删除失败'))
  }
}

async function refreshAll(): Promise<void> {
  await loadPacks()
  await nextTick()
  initMap()
  await load()
}

async function indexGeo(): Promise<void> {
  if (!libraryId.value) {
    ElMessage.warning('请先选择媒体库')
    return
  }
  try {
    const task = await geoApi.geoIndex(libraryId.value)
    ElMessage.success(`地点索引任务已提交 #${task.taskId}，完成后点击“刷新”`)
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交地点索引失败'))
  }
}

onMounted(async () => {
  await library.load()
  await loadPacks()
  libraryId.value = library.libraries[0]?.id
  await nextTick()
  initMap()
  await load()
})

onBeforeUnmount(destroyMap)
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">地图</h2>
        <p class="ca-page-subtitle">
          按 GPS 网格聚合（geohash） · 本地离线瓦片或网格视图，不调用在线地图服务
        </p>
      </div>
      <div class="spacer" />
      <el-select v-model="libraryId" placeholder="选择媒体库" style="width: 170px" @change="load">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <div v-if="!rasterPack" class="zoom">
        <span class="ca-muted small">缩放 {{ zoom }}</span>
        <el-slider v-model="zoom" :min="3" :max="13" :step="1" style="width: 140px" @change="load" />
      </div>
      <el-button :icon="Location" @click="indexGeo">地点索引</el-button>
      <el-button :icon="Delete" @click="packsVisible = true">瓦片包</el-button>
      <el-button :icon="Refresh" :loading="loading" @click="refreshAll">刷新</el-button>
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
      description="可点击右上角“瓦片包”在线安装或上传本地 .pmtiles；安装后自动切换为底图视图。"
    />
    <el-alert
      v-else-if="rasterPack"
      class="offline-hint"
      type="success"
      :closable="false"
      show-icon
      :title="`底图：${rasterPack.name}（z${rasterPack.minZoom}-${rasterPack.maxZoom}）`"
      :description="rasterPack.attribution || '© OpenStreetMap contributors'"
    />

    <div class="map-layout">
      <section class="ca-card map-card" v-loading="loading">
        <div v-if="rasterPack" ref="mapEl" class="maplibre"></div>
        <svg v-else class="map-svg" :viewBox="`0 0 ${VIEW_W} ${VIEW_H}`" role="img" aria-label="地点聚合图">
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
        <div class="map-legend ca-muted small">
          {{ rasterPack ? '点击圆点查看地点资产 · 移动/缩放自动重新聚合' : '圆点大小 = 该网格内资产数量 · 点击查看地点资产' }}
        </div>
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

    <el-drawer v-model="packsVisible" title="离线瓦片包（PMTiles）" size="520px">
      <div class="pack-list">
        <div v-for="pack in packs" :key="pack.name" class="pack-row">
          <div class="pack-info">
            <b>{{ pack.name }}</b>
            <span class="ca-muted small">
              {{ formatBytes(pack.sizeBytes ?? 0) }} · z{{ pack.minZoom }}-{{ pack.maxZoom }} ·
              {{ pack.tileType === 2 ? 'PNG' : pack.tileType === 4 ? 'WebP' : '矢量' }}
            </span>
            <span class="ca-muted small mono">{{ (pack.sha256 || '').slice(0, 16) }}…</span>
          </div>
          <el-button link type="danger" size="small" @click="removePack(pack)">删除</el-button>
        </div>
        <span v-if="!packs.length" class="ca-muted">尚未安装瓦片包</span>
      </div>

      <el-divider content-position="left">在线安装</el-divider>
      <el-form label-position="top" size="small">
        <el-form-item label="包名称（字母/数字/-_）">
          <el-input v-model="onlineName" placeholder="例如 cn" />
        </el-form-item>
        <el-form-item label="PMTiles 下载地址（http/https）">
          <el-input v-model="onlineUrl" placeholder="https://example.com/cn.pmtiles" />
        </el-form-item>
        <el-form-item label="SHA-256（可选，强烈建议）">
          <el-input v-model="onlineSha" placeholder="下载后校验，防篡改" />
        </el-form-item>
        <el-button type="primary" :loading="installing" @click="installOnline">下载并安装</el-button>
      </el-form>

      <el-divider content-position="left">离线安装</el-divider>
      <el-form label-position="top" size="small">
        <el-form-item label="包名称">
          <el-input v-model="uploadName" placeholder="例如 cn" />
        </el-form-item>
        <el-form-item label="选择 .pmtiles 文件（≤ 2GB）">
          <input type="file" accept=".pmtiles" @change="onFile" />
        </el-form-item>
        <el-button :loading="installing" @click="uploadPack">上传安装</el-button>
      </el-form>
      <p class="ca-muted small">
        离线导入也可在运维侧直接拷贝到 <code>data/maps/</code> 后点击“刷新”，见部署手册 §5.1。
      </p>
    </el-drawer>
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
.maplibre {
  width: 100%;
  height: 480px;
  border-radius: 8px;
  overflow: hidden;
  background: #0f172a;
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
.pack-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.pack-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--ca-border);
  border-radius: 8px;
}
.pack-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
@media (max-width: 900px) {
  .map-layout {
    grid-template-columns: 1fr;
  }
}
</style>