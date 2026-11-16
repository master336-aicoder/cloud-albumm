<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import type { Share, ShareAccess } from '@/api/types'
import { shareApi } from '@/api/modules/share'
import { useAuthStore } from '@/stores/auth'
import ShareDialog from '@/components/share/ShareDialog.vue'
import ShareLinkBox from '@/components/share/ShareLinkBox.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatDateTime, relativeTime } from '@/utils/format'

const route = useRoute()
const auth = useAuthStore()

const shares = ref<Share[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const status = ref('')
const page = ref(1)
const size = ref(20)
const total = ref(0)
const hasMore = ref(false)
const dialog = ref(false)
const editing = ref<Share | null>(null)
const defaults = ref<{ scope?: string; targetId?: number }>({})

const auditVisible = ref(false)
const auditShare = ref<Share | null>(null)
const accesses = ref<ShareAccess[]>([])
const auditLoading = ref(false)
const auditPage = ref(1)
const auditTotal = ref(0)

const statusMap: Record<string, { label: string; type: 'success' | 'info' | 'danger' | 'warning' }> = {
  ACTIVE: { label: '生效中', type: 'success' },
  EXPIRED: { label: '已过期', type: 'info' },
  REVOKED: { label: '已吊销', type: 'danger' },
  EXHAUSTED: { label: '次数用尽', type: 'warning' }
}

function shareLink(share: Share): string {
  return `${window.location.origin}/s/${share.token}`
}

function scopeLabel(scope: string): string {
  return scope === 'ALBUM' ? '相册' : scope === 'ASSETS' ? '指定条目' : '收集上传'
}

async function load(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  try {
    const result = await shareApi.list({ page: page.value, size: size.value, status: status.value || undefined })
    shares.value = result.items
    total.value = result.total
    hasMore.value = result.hasMore
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.5 API-SHR-01') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editing.value = null
  defaults.value = {}
  dialog.value = true
}

function openEdit(share: Share): void {
  editing.value = share
  defaults.value = {}
  dialog.value = true
}

function onSaved(share: Share): void {
  const index = shares.value.findIndex((item) => item.id === share.id)
  if (index >= 0) shares.value.splice(index, 1, share)
  else shares.value.unshift(share)
}

async function revoke(share: Share): Promise<void> {
  try {
    await ElMessageBox.confirm('吊销后访客立即无法访问，已打开页面下次请求会被拒绝。', '吊销分享', { type: 'warning' })
    const updated = await shareApi.update(share.id, { status: 'REVOKED' })
    const index = shares.value.findIndex((item) => item.id === share.id)
    if (index >= 0) shares.value.splice(index, 1, updated)
    ElMessage.success('已吊销')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.5 API-SHR-02/03') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function remove(share: Share): Promise<void> {
  try {
    await ElMessageBox.confirm('删除分享及条目关系，该操作不可恢复。', '删除分享', { type: 'warning' })
    await shareApi.remove(share.id)
    shares.value = shares.value.filter((item) => item.id !== share.id)
    ElMessage.success('已删除')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.5 API-SHR-02/03') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function openAudit(share: Share): Promise<void> {
  auditShare.value = share
  auditVisible.value = true
  auditPage.value = 1
  await loadAccess()
}

async function loadAccess(): Promise<void> {
  if (!auditShare.value) return
  auditLoading.value = true
  try {
    const result = await shareApi.accesses(auditShare.value.id, { page: auditPage.value, size: 20 })
    accesses.value = result.items
    auditTotal.value = result.total
  } catch (error) {
    if (isContractPending(error)) {
      ElMessage.warning(contractHint(error, '§7.5 API-SHR-04') ?? '')
    } else {
      ElMessage.error(errorMessage(error))
    }
    accesses.value = []
  } finally {
    auditLoading.value = false
  }
}

watch(status, () => {
  page.value = 1
  void load()
})

onMounted(async () => {
  await load()
  if (route.query.create === '1') {
    editing.value = null
    defaults.value = {
      scope: typeof route.query.scope === 'string' ? route.query.scope : undefined,
      targetId: route.query.targetId ? Number(route.query.targetId) : undefined
    }
    dialog.value = true
  }
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">分享管理</h2>
        <p class="ca-page-subtitle">密码、有效期、禁下载、水印与访问审计 · 共 {{ total }} 条</p>
      </div>
      <div class="spacer" />
      <el-select v-model="status" placeholder="全部状态" clearable style="width: 140px">
        <el-option label="生效中" value="ACTIVE" />
        <el-option label="已过期" value="EXPIRED" />
        <el-option label="已吊销" value="REVOKED" />
        <el-option label="次数用尽" value="EXHAUSTED" />
      </el-select>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <el-button v-if="auth.can('CREATE_SHARE')" type="primary" :icon="Plus" @click="openCreate">创建分享</el-button>
    </div>

    <div v-if="loading" class="ca-card">
      <el-skeleton :rows="6" animated />
    </div>

    <div v-else-if="pending" class="ca-card">
      <EmptyState
        title="分享接口待接入"
        :description="errorText"
        icon="🔗"
        pending
        :error="errorText"
        @retry="load"
      >
        <el-button @click="openCreate">仍要创建分享</el-button>
      </EmptyState>
    </div>

    <div v-else-if="!shares.length" class="ca-card">
      <EmptyState title="还没有分享链接" description="从相册或时间轴创建分享，可设置密码、有效期与下载权限。" icon="🔗">
        <el-button type="primary" @click="openCreate">创建分享</el-button>
      </EmptyState>
    </div>

    <div v-else class="ca-table-card">
      <el-table :data="shares" size="small">
        <el-table-column label="标题 / 范围" min-width="190">
          <template #default="{ row }">
            <div class="share-title">{{ row.title || `${scopeLabel(row.scope)}分享` }}</div>
            <div class="ca-muted small">{{ scopeLabel(row.scope) }}<span v-if="row.targetId"> · #{{ row.targetId }}</span></div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusMap[row.status]?.type ?? 'info'" size="small">{{ statusMap[row.status]?.label ?? row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="有效期" width="150">
          <template #default="{ row }">{{ row.expiresAt ? formatDateTime(row.expiresAt) : '长期' }}</template>
        </el-table-column>
        <el-table-column label="访问" width="130">
          <template #default="{ row }">
            <div>{{ row.viewCount ?? 0 }} 次</div>
            <div class="ca-muted small">{{ row.lastAccessAt ? relativeTime(row.lastAccessAt) : '尚未访问' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="访问控制" width="150">
          <template #default="{ row }">
            <el-tag v-if="row.passwordProtected" size="small" type="warning">密码</el-tag>
            <el-tag v-if="row.allowDownload" size="small" type="success">可下载</el-tag>
            <el-tag v-if="row.watermark" size="small">水印</el-tag>
            <span v-if="!row.passwordProtected && !row.allowDownload && !row.watermark" class="ca-muted small">默认</span>
          </template>
        </el-table-column>
        <el-table-column label="链接" width="150">
          <template #default="{ row }">
            <ShareLinkBox :url="shareLink(row)" :title="row.title" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button link size="small" @click="openAudit(row)">审计</el-button>
            <el-button link size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="row.status === 'ACTIVE'" link type="warning" size="small" @click="revoke(row)">吊销</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        layout="prev, pager, next"
        background
        @current-change="load"
      />
    </div>

    <ShareDialog v-model="dialog" :share="editing" :defaults="defaults" @saved="onSaved" />

    <el-drawer v-model="auditVisible" :title="`访问审计 · ${auditShare?.title ?? ''}`" size="640px">
      <el-table :data="accesses" v-loading="auditLoading" size="small" empty-text="暂无访问记录">
        <el-table-column prop="action" label="动作" width="110" />
        <el-table-column prop="ip" label="IP" width="140" />
        <el-table-column prop="userAgent" label="User-Agent" min-width="220" show-overflow-tooltip />
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.occurredAt) }}</template>
        </el-table-column>
      </el-table>
      <div class="audit-pager">
        <el-pagination
          v-model:current-page="auditPage"
          :page-size="20"
          :total="auditTotal"
          layout="prev, pager, next"
          small
          @current-change="loadAccess"
        />
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.share-title {
  font-weight: 600;
  font-size: 13px;
}
.small {
  font-size: 11px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
.audit-pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>