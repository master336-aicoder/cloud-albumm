<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { Album, AlbumRule } from '@/api/types'
import { albumApi } from '@/api/modules/organize'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { useLibraryStore } from '@/stores/library'

const props = defineProps<{
  modelValue: boolean
  album?: Album | null
  libraryId?: number | null
  parentId?: number | null
}>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; saved: [album: Album] }>()

const library = useLibraryStore()
const submitting = ref(false)
const errorText = ref('')
const albums = ref<Album[]>([])

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const form = reactive({
  name: '',
  description: '',
  libraryId: null as number | null,
  parentId: null as number | null,
  isSmart: false,
  rule: {
    camera: '',
    city: '',
    tagId: undefined as number | undefined,
    personId: undefined as number | undefined,
    from: '',
    to: '',
    rating: undefined as number | undefined,
    format: '',
    hasGps: false
  }
})

function reset(): void {
  const album = props.album
  form.name = album?.name ?? ''
  form.description = album?.description ?? ''
  form.libraryId = album?.libraryId ?? props.libraryId ?? library.currentId
  form.parentId = album?.parentId ?? props.parentId ?? null
  form.isSmart = Boolean(album?.isSmart)
  form.rule = {
    camera: album?.rule?.camera ?? '',
    city: album?.rule?.city ?? '',
    tagId: album?.rule?.tagId,
    personId: album?.rule?.personId,
    from: album?.rule?.from ?? '',
    to: album?.rule?.to ?? '',
    rating: album?.rule?.rating,
    format: album?.rule?.format ?? '',
    hasGps: Boolean(album?.rule?.hasGps)
  }
  errorText.value = ''
}

async function loadAlbums(): Promise<void> {
  try {
    const page = await albumApi.list({ libraryId: form.libraryId ?? undefined, size: 200 })
    albums.value = page.items.filter((item) => item.id !== props.album?.id)
  } catch {
    albums.value = []
  }
}

async function submit(): Promise<void> {
  if (!form.name.trim()) {
    errorText.value = '请输入相册名称'
    return
  }
  if (!form.libraryId) {
    errorText.value = '请选择媒体库'
    return
  }
  submitting.value = true
  errorText.value = ''
  const rule: AlbumRule = {}
  if (form.isSmart) {
    if (form.rule.camera) rule.camera = form.rule.camera
    if (form.rule.city) rule.city = form.rule.city
    if (form.rule.tagId) rule.tagId = form.rule.tagId
    if (form.rule.personId) rule.personId = form.rule.personId
    if (form.rule.from) rule.from = form.rule.from
    if (form.rule.to) rule.to = form.rule.to
    if (form.rule.rating) rule.rating = form.rule.rating
    if (form.rule.format) rule.format = form.rule.format
    if (form.rule.hasGps) rule.hasGps = true
  }
  try {
    const saved = props.album
      ? await albumApi.update(props.album.id, {
          name: form.name.trim(),
          description: form.description,
          parentId: form.parentId,
          rule: form.isSmart ? rule : undefined
        })
      : await albumApi.create({
          name: form.name.trim(),
          libraryId: form.libraryId,
          description: form.description || undefined,
          parentId: form.parentId ?? undefined,
          isSmart: form.isSmart,
          rule: form.isSmart ? rule : undefined
        })
    ElMessage.success(props.album ? '相册已更新' : '相册已创建')
    emit('saved', saved)
    visible.value = false
  } catch (error) {
    if (isContractPending(error)) {
      errorText.value = contractHint(error, '§7.4 API-ORG-01/02') ?? ''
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
  <el-dialog v-model="visible" :title="album ? '编辑相册' : '新建相册'" width="600px" append-to-body>
    <el-alert v-if="errorText" class="dialog-alert" type="warning" :closable="false" show-icon :title="errorText" />
    <el-form label-width="88px" label-position="left">
      <el-form-item label="名称" required>
        <el-input v-model="form.name" maxlength="128" show-word-limit placeholder="例如：2026 京都" />
      </el-form-item>
      <el-form-item label="描述">
        <el-input v-model="form.description" type="textarea" :rows="2" maxlength="512" />
      </el-form-item>
      <el-form-item label="所属媒体库">
        <el-select v-model="form.libraryId" placeholder="选择媒体库" style="width: 100%" :disabled="Boolean(album)">
          <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="父相册">
        <el-select v-model="form.parentId" placeholder="无（顶层相册）" clearable style="width: 100%">
          <el-option v-for="item in albums" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="智能相册">
        <el-switch v-model="form.isSmart" :disabled="Boolean(album)" />
        <span class="form-tip">智能相册按规则动态查询，不手工添加条目。</span>
      </el-form-item>

      <div v-if="form.isSmart" class="rule-box">
        <div class="rule-title">规则条件</div>
        <el-form-item label="相机">
          <el-input v-model="form.rule.camera" placeholder="相机型号，包含匹配" />
        </el-form-item>
        <el-form-item label="城市">
          <el-input v-model="form.rule.city" placeholder="例如：京都" />
        </el-form-item>
        <el-form-item label="时间范围">
          <el-date-picker
            v-model="form.rule.from"
            type="datetime"
            placeholder="开始"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            style="width: 48%"
          />
          <span class="range-sep">至</span>
          <el-date-picker
            v-model="form.rule.to"
            type="datetime"
            placeholder="结束"
            value-format="YYYY-MM-DDTHH:mm:ssZ"
            style="width: 48%"
          />
        </el-form-item>
        <el-form-item label="标签 ID">
          <el-input-number v-model="form.rule.tagId" :min="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="人物 ID">
          <el-input-number v-model="form.rule.personId" :min="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="评分">
          <el-input-number v-model="form.rule.rating" :min="1" :max="5" controls-position="right" />
        </el-form-item>
        <el-form-item label="格式">
          <el-input v-model="form.rule.format" placeholder="jpg / png / heic…" />
        </el-form-item>
        <el-form-item label="含 GPS">
          <el-switch v-model="form.rule.hasGps" />
        </el-form-item>
      </div>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">{{ album ? '保存' : '创建' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-alert {
  margin-bottom: 12px;
}
.form-tip {
  font-size: 11px;
  color: var(--ca-muted);
  margin-left: 10px;
}
.rule-box {
  border: 1px solid var(--ca-border);
  border-radius: 10px;
  padding: 12px 14px 0;
  background: #f8fafc;
}
.rule-title {
  font-size: 12px;
  font-weight: 700;
  color: #475569;
  margin-bottom: 8px;
}
.range-sep {
  display: inline-block;
  width: 4%;
  text-align: center;
  color: var(--ca-muted);
  font-size: 12px;
}
</style>