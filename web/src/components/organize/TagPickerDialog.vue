<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { Tag } from '@/api/types'
import { tagApi } from '@/api/modules/organize'
import { useLibraryStore } from '@/stores/library'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const props = defineProps<{ modelValue: boolean; assetIds: number[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean]; done: [] }>()

const library = useLibraryStore()
const tags = ref<Tag[]>([])
const selected = ref<number[]>([])
const newNames = ref('')
const loading = ref(false)
const submitting = ref(false)
const errorText = ref('')

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

async function load(): Promise<void> {
  loading.value = true
  errorText.value = ''
  selected.value = []
  newNames.value = ''
  try {
    tags.value = await tagApi.list({ libraryId: library.currentId ?? undefined })
  } catch (error) {
    if (isContractPending(error)) {
      errorText.value = contractHint(error, '§7.4 API-ORG-04/05') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

async function submit(): Promise<void> {
  if (!props.assetIds.length) return
  const names = newNames.value
    .split(/[,，\s]+/)
    .map((item) => item.trim())
    .filter(Boolean)
  if (!selected.value.length && !names.length) {
    ElMessage.warning('请选择已有标签或输入新标签')
    return
  }
  submitting.value = true
  let success = 0
  let failed = 0
  try {
    for (const assetId of props.assetIds) {
      try {
        await tagApi.addToAsset(assetId, {
          tagIds: selected.value.length ? selected.value : undefined,
          names: names.length ? names : undefined
        })
        success += 1
      } catch (error) {
        failed += 1
        if (isContractPending(error)) {
          errorText.value = contractHint(error, '§7.4 API-ORG-04/05') ?? ''
          break
        }
      }
    }
    if (success > 0) {
      ElMessage.success(`已为 ${success} 项添加标签${failed ? `，${failed} 项失败` : ''}`)
    }
    if (!failed || success > 0) {
      visible.value = false
      emit('done')
    }
    if (!success) {
      ElMessage.error(errorText.value || '打标签失败')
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
  <el-dialog v-model="visible" title="批量打标签" width="500px" append-to-body>
    <el-alert v-if="errorText" class="dialog-alert" type="warning" :closable="false" show-icon :title="errorText" />
    <el-form label-width="72px" label-position="left">
      <el-form-item label="已有标签">
        <el-select v-model="selected" multiple filterable placeholder="选择标签" style="width: 100%" :loading="loading">
          <el-option v-for="tag in tags" :key="tag.id" :label="`${tag.name}（${tag.count}）`" :value="tag.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="新标签">
        <el-input v-model="newNames" placeholder="用逗号或空格分隔，例如：旅行 孩子" />
      </el-form-item>
    </el-form>
    <p class="ca-muted dialog-tip">已选 {{ assetIds.length }} 项；单资产最多 20 个标签，重名会自动复用。</p>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">应用标签</el-button>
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