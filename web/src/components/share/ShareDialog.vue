<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { Album, Share, ShareCreatePayload } from '@/api/types'
import { albumApi } from '@/api/modules/organize'
import { shareApi } from '@/api/modules/share'
import { useLibraryStore } from '@/stores/library'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const props = defineProps<{
  modelValue: boolean
  share?: Share | null
  defaults?: { scope?: string; targetId?: number }
}>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [share: Share] }>()

const library = useLibraryStore()
const albums = ref<Album[]>([])
const submitting = ref(false)
const errorText = ref('')
const activeTab = ref<'basic' | 'security'>('basic')

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const form = reactive({
  scope: 'ALBUM',
  title: '',
  targetId: undefined as number | undefined,
  assetIds: '',
  password: '',
  ttlDays: 7,
  maxViews: 0,
  allowDownload: false,
  allowOriginal: false,
  hideGps: true,
  watermark: false,
  status: 'ACTIVE',
  expiresAt: ''
})

async function loadAlbums(): Promise<void> {
  try {
    const page = await albumApi.list({ libraryId: library.currentId ?? undefined, size: 200 })
    albums.value = page.items
  } catch {
    albums.value = []
  }
}

function reset(): void {
  const share = props.share
  form.scope = share?.scope ?? props.defaults?.scope ?? 'ALBUM'
  form.title = share?.title ?? ''
  form.targetId = share?.targetId ?? props.defaults?.targetId
  form.assetIds = ''
  form.password = ''
  form.ttlDays = share?.expiresAt
    ? Math.max(1, Math.min(365, Math.ceil((new Date(share.expiresAt).getTime() - Date.now()) / 86_400_000)))
    : 7
  form.maxViews = share?.maxViews ?? 0
  form.allowDownload = share?.allowDownload ?? false
  form.allowOriginal = share?.allowOriginal ?? false
  form.hideGps = share?.hideGps ?? true
  form.watermark = share?.watermark ?? false
  form.status = share?.status ?? 'ACTIVE'
  form.expiresAt = share?.expiresAt ?? ''
  errorText.value = ''
  activeTab.value = 'basic'
}

function parseIds(): number[] {
  return form.assetIds
    .split(/[,，\s]+/)
    .map((item) => Number(item.trim()))
    .filter((item) => Number.isFinite(item) && item > 0)
}

async function submit(): Promise<void> {
  errorText.value = ''
  if (form.scope === 'ALBUM' && !form.targetId) {
    errorText.value = '请选择要分享的相册'
    return
  }
  if (form.scope === 'ASSETS' && !parseIds().length) {
    errorText.value = '请输入至少一个资产 ID'
    return
  }
  if (form.password && (form.password.length < 4 || form.password.length > 32)) {
    errorText.value = '密码长度需为 4–32 位'
    return
  }
  if (form.ttlDays < 1 || form.ttlDays > 365) {
    errorText.value = '有效期需为 1–365 天'
    return
  }
  submitting.value = true
  try {
    if (props.share) {
      const updated = await shareApi.update(props.share.id, {
        status: form.status,
        ttlDays: form.ttlDays,
        allowDownload: form.allowDownload,
        allowOriginal: form.allowOriginal,
        watermark: form.watermark,
        maxViews: form.maxViews || undefined,
        ...(form.password ? { password: form.password } : {})
      })
      ElMessage.success('分享已更新')
      emit('saved', updated)
      visible.value = false
      return
    }
    const payload: ShareCreatePayload = {
      scope: form.scope,
      title: form.title.trim() || undefined,
      targetId: form.scope === 'ALBUM' ? form.targetId : undefined,
      assetIds: form.scope === 'ASSETS' ? parseIds() : undefined,
      password: form.password || undefined,
      ttlDays: form.ttlDays,
      maxViews: form.maxViews || undefined,
      allowDownload: form.allowDownload,
      allowOriginal: form.allowOriginal,
      hideGps: form.hideGps,
      watermark: form.watermark
    }
    const created = await shareApi.create(payload)
    ElMessage.success('分享链接已创建')
    emit('saved', created)
    visible.value = false
  } catch (error) {
    if (isContractPending(error)) {
      errorText.value = contractHint(error, '§7.5 API-SHR-01') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    submitting.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      reset()
      void loadAlbums()
    }
  }
)
</script>

<template>
  <el-dialog v-model="visible" :title="share ? '编辑分享' : '创建分享'" width="600px" append-to-body>
    <el-alert v-if="errorText" class="dialog-alert" type="warning" :closable="false" show-icon :title="errorText" />
    <el-tabs v-model="activeTab">
      <el-tab-pane label="范围与有效期" name="basic">
        <el-form label-width="96px" label-position="left">
          <el-form-item label="分享范围">
            <el-radio-group v-model="form.scope" :disabled="Boolean(share)">
              <el-radio-button value="ALBUM">相册</el-radio-button>
              <el-radio-button value="ASSETS">指定条目</el-radio-button>
              <el-radio-button value="COLLECT">收集上传</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item v-if="!share" label="标题">
            <el-input v-model="form.title" maxlength="128" placeholder="留空使用相册名称" />
          </el-form-item>
          <el-form-item v-if="form.scope === 'ALBUM'" label="相册">
            <el-select v-model="form.targetId" placeholder="选择相册" style="width: 100%" filterable>
              <el-option v-for="album in albums" :key="album.id" :label="`${album.name}（${album.assetCount}）`" :value="album.id" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="form.scope === 'ASSETS'" label="资产 ID">
            <el-input v-model="form.assetIds" type="textarea" :rows="2" placeholder="逗号分隔，最多 500 条" />
          </el-form-item>
          <el-form-item label="有效期">
            <el-input-number v-model="form.ttlDays" :min="1" :max="365" controls-position="right" />
            <span class="unit">天</span>
          </el-form-item>
          <el-form-item label="访问上限">
            <el-input-number v-model="form.maxViews" :min="0" controls-position="right" />
            <span class="unit">0 = 不限</span>
          </el-form-item>
          <el-form-item v-if="share" label="状态">
            <el-select v-model="form.status" style="width: 100%">
              <el-option label="生效中" value="ACTIVE" />
              <el-option label="已吊销" value="REVOKED" />
            </el-select>
          </el-form-item>
        </el-form>
      </el-tab-pane>

      <el-tab-pane label="访问控制" name="security">
        <el-form label-width="112px" label-position="left">
          <el-form-item label="访问密码">
            <el-input v-model="form.password" type="password" show-password placeholder="留空则无需密码（4–32 位）" />
          </el-form-item>
          <el-form-item label="允许下载">
            <el-switch v-model="form.allowDownload" />
          </el-form-item>
          <el-form-item label="允许下载原图">
            <el-switch v-model="form.allowOriginal" :disabled="!form.allowDownload" />
          </el-form-item>
          <el-form-item label="隐藏 GPS">
            <el-switch v-model="form.hideGps" />
          </el-form-item>
          <el-form-item label="服务端水印">
            <el-switch v-model="form.watermark" />
          </el-form-item>
          <el-alert type="info" :closable="false" show-icon title="水印由服务端合成，前端不重复叠加。禁下载仅提升门槛，不构成安全边界。" />
        </el-form>
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">{{ share ? '保存' : '创建分享' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-alert {
  margin-bottom: 12px;
}
.unit {
  margin-left: 8px;
  font-size: 12px;
  color: var(--ca-muted);
}
</style>