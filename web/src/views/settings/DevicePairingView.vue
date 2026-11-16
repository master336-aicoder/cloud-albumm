<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Connection, CopyDocument, Refresh, SwitchButton } from '@element-plus/icons-vue'
import { deviceApi, type DeviceItem, type PairingCode } from '@/api/modules/device'
import { formatDateTime } from '@/utils/format'

const devices = ref<DeviceItem[]>([])
const loading = ref(false)
const creating = ref(false)
const pairing = ref<PairingCode | null>(null)
const deviceName = ref('')
const now = ref(Date.now())
let timer: number | null = null

const activeDevices = computed(() => devices.value.filter((item) => !item.revoked))
const revokedDevices = computed(() => devices.value.filter((item) => item.revoked))

const remainSeconds = computed(() => {
  if (!pairing.value) return 0
  return Math.max(0, Math.round((new Date(pairing.value.expiresAt).getTime() - now.value) / 1000))
})
const remainLabel = computed(() => {
  const value = remainSeconds.value
  if (!pairing.value) return ''
  if (value <= 0) return '已过期，请重新生成'
  const minute = Math.floor(value / 60)
  const second = value % 60
  return `${minute}:${String(second).padStart(2, '0')} 后失效`
})
const codeGroups = computed(() => (pairing.value ? pairing.value.code.match(/.{1,4}/g) ?? [] : []))

async function load(): Promise<void> {
  loading.value = true
  try {
    devices.value = await deviceApi.list()
  } catch {
    // 全局错误提示
  } finally {
    loading.value = false
  }
}

async function generate(): Promise<void> {
  creating.value = true
  try {
    pairing.value = await deviceApi.createPairing(deviceName.value)
    now.value = Date.now()
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    creating.value = false
  }
}

async function copyCode(): Promise<void> {
  if (!pairing.value) return
  try {
    await navigator.clipboard.writeText(pairing.value.code)
    ElMessage.success('配对码已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择')
  }
}

async function revoke(item: DeviceItem): Promise<void> {
  await ElMessageBox.confirm(
    `撤销设备「${item.name}」？撤销后该设备的 refresh 令牌立即失效。`,
    '远程下线',
    { type: 'warning' }
  )
  await deviceApi.revoke(item.id)
  ElMessage.success('设备已下线')
  await load()
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="device-page">
    <header class="page-head">
      <div>
        <h2>设备配对</h2>
        <p class="ca-muted">为桌面/移动客户端签发一次性配对码，并管理已配对设备</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </header>

    <el-card shadow="never" class="section">
      <template #header><span class="section-title">生成配对码</span></template>
      <p class="section-desc">
        配对码 8 位、10 分钟内有效且只能使用一次。客户端在「连接实例 → 配对码」输入后即完成设备绑定。
      </p>
      <div class="generate-row">
        <el-input v-model="deviceName" placeholder="设备备注（可选，例如：客厅 Windows）" class="name-input" />
        <el-button type="primary" :icon="Connection" :loading="creating" @click="generate">生成配对码</el-button>
      </div>

      <div v-if="pairing" class="code-panel">
        <div class="code-groups">
          <span v-for="(group, index) in codeGroups" :key="index" class="code-group">{{ group }}</span>
        </div>
        <div class="code-meta">
          <el-tag :type="remainSeconds > 0 ? 'success' : 'danger'" effect="plain">{{ remainLabel }}</el-tag>
          <el-button :icon="CopyDocument" size="small" @click="copyCode">复制</el-button>
        </div>
      </div>
    </el-card>

    <el-card shadow="never" class="section">
      <template #header>
        <div class="card-head">
          <span class="section-title">已配对设备（{{ activeDevices.length }}）</span>
          <span class="ca-muted">撤销后 access/refresh 立即失效</span>
        </div>
      </template>
      <el-table v-loading="loading" :data="activeDevices" size="small">
        <el-table-column prop="name" label="设备" min-width="180" show-overflow-tooltip />
        <el-table-column prop="platform" label="平台" width="110" />
        <el-table-column prop="clientVersion" label="版本" width="90">
          <template #default="{ row }">{{ row.clientVersion || '—' }}</template>
        </el-table-column>
        <el-table-column prop="userDisplayName" label="账号" width="120">
          <template #default="{ row }">{{ row.userDisplayName || '—' }}</template>
        </el-table-column>
        <el-table-column label="最近活跃" width="170">
          <template #default="{ row }">
            <span class="ca-muted">{{ row.lastSeenAt ? formatDateTime(row.lastSeenAt) : '从未' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button link size="small" type="danger" :icon="SwitchButton" @click="revoke(row)">下线</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!activeDevices.length" description="暂无在线设备" :image-size="72" />

      <el-collapse v-if="revokedDevices.length" class="revoked">
        <el-collapse-item :title="`已下线设备（${revokedDevices.length}）`" name="revoked">
          <el-table :data="revokedDevices" size="small">
            <el-table-column prop="name" label="设备" min-width="180" show-overflow-tooltip />
            <el-table-column prop="platform" label="平台" width="110" />
            <el-table-column prop="userDisplayName" label="账号" width="120" />
            <el-table-column prop="deviceId" label="设备标识" min-width="160" show-overflow-tooltip />
          </el-table>
        </el-collapse-item>
      </el-collapse>
    </el-card>
  </div>
</template>

<style scoped>
.device-page {
  max-width: 1020px;
  margin: 0 auto;
  padding: 20px 24px 48px;
}
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0 0 4px;
  font-size: 20px;
}
.page-head p {
  margin: 0;
  font-size: 12px;
}
.section {
  margin-bottom: 14px;
  border: 1px solid var(--ca-border);
  border-radius: 12px;
}
.section-title {
  font-weight: 700;
  font-size: 14px;
}
.section-desc {
  margin: 0 0 12px;
  font-size: 12px;
  color: var(--ca-muted);
  line-height: 1.7;
}
.generate-row {
  display: flex;
  gap: 10px;
}
.name-input {
  max-width: 340px;
}
.code-panel {
  margin-top: 16px;
  padding: 16px 18px;
  border-radius: 12px;
  background: linear-gradient(135deg, #eef2ff, #ecfeff);
  border: 1px solid #c7d2fe;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.code-groups {
  display: flex;
  gap: 10px;
}
.code-group {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  font-size: 26px;
  letter-spacing: 3px;
  font-weight: 700;
  color: #312e81;
  background: #fff;
  border-radius: 9px;
  padding: 6px 12px;
  border: 1px solid #c7d2fe;
}
.code-meta {
  display: flex;
  align-items: center;
  gap: 10px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.revoked {
  margin-top: 10px;
}
</style>