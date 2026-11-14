<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { Album } from '@/api/types'
import { albumApi } from '@/api/modules/organize'
import { useLibraryStore } from '@/stores/library'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const props = defineProps<{ modelValue: boolean; assetIds: number[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; done: [] }>()

const library = useLibraryStore()
const albums = ref<Album[]>([])
const albumId = ref<number | null>(null)
const loading = ref(false)
const submitting = ref(false)
const pending = ref(false)
const errorText = ref('')

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

async function load(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  try {
    const page = await albumApi.list({ libraryId: library.currentId ?? undefined, size: 200 })
    albums.value = page.items
    if (!albumId.value) albumId.value = page.items[0]?.id ?? null
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-01/02') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

async function createAndAdd(): Promise<void> {
  if (!library.currentId) {
    ElMessage.warning('请先选择媒体库')
    return
  }
  try {
    const { value } = await ElMessageBox.prompt('相册名称', '新建相册', {
      confirmButtonText: '创建并加入',
      cancelButtonText: '取消',
      inputPattern: /^.{1,128}$/,
      inputErrorMessage: '名称长度需为 1–128'
    })
    const created = await albumApi.create({ name: value.trim(), libraryId: library.currentId })
    albumId.value = created.id
    albums.value = [created, ...albums.value]
    await submit()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-01/02') ?? ''
    } else {
      ElMessage.error(errorMessage(error))
    }
  }
}

async function submit(): Promise<void> {
  if (!albumId.value) {
    ElMessage.warning('请选择目标相册')
    return
  }
  submitting.value = true
  try {
    const result = await albumApi.addAssets(albumId.value, props.assetIds)
    ElMessage.success(`已加入 ${result.added} 项，跳过 ${result.skipped} 项`)
    visible.value = false
    emit('done')
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-03') ?? ''
    } else {
      ElMessage.error(errorMessage(error))
    }
  } finally {
    submitting.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) void load()
  }
)
</script>

<template>
  <el-dialog v-model="visible" title="加入相册" width="480px" append-to-body>
    <el-alert v-if="errorText" class="dialog-alert" type="warning" :closable="false" show-icon :title="errorText" />
    <el-form label-width="80px" label-position="left">
      <el-form-item label="目标相册">
        <el-select v-model="albumId" placeholder="选择相册" style="width: 100%" :loading="loading">
          <el-option v-for="item in albums" :key="item.id" :label="`${item.name}（${item.assetCount}）`" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="">
        <el-button link type="primary" @click="createAndAdd">+ 新建相册并加入</el-button>
      </el-form-item>
    </el-form>
    <p class="ca-muted dialog-tip">已选 {{ assetIds.length }} 项；相册内已存在的条目会自动跳过。</p>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="pending || !albumId" @click="submit">加入</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-alert {
  margin-bottom: 12px;
}
.dialog-tip {
  font-size: 12px;
  margin: 0;
}
</style>