<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Edit, User } from '@element-plus/icons-vue'
import type { Person, TimelineItem } from '@/api/types'
import { peopleApi } from '@/api/modules/organize'
import { withToken } from '@/api/token'
import { useAssetStore } from '@/stores/ui'
import PhotoGrid from '@/components/media/PhotoGrid.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const route = useRoute()
const router = useRouter()
const assets = useAssetStore()

const person = ref<Person | null>(null)
const items = ref<TimelineItem[]>([])
const loading = ref(true)
const pending = ref(false)
const errorText = ref('')

const personId = computed(() => Number(route.params.id))

async function load(): Promise<void> {
  loading.value = true
  pending.value = false
  try {
    const [info, page] = await Promise.all([
      peopleApi.get(personId.value),
      peopleApi.assets(personId.value, { size: 200 })
    ])
    person.value = info
    items.value = page.items
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-06/07') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

async function rename(): Promise<void> {
  if (!person.value) return
  const { ElMessageBox } = await import('element-plus')
  try {
    const { value } = await ElMessageBox.prompt('人物名称', '命名人物', {
      inputValue: person.value.name,
      confirmButtonText: '保存',
      cancelButtonText: '取消'
    })
    const updated = await peopleApi.rename(personId.value, value.trim())
    person.value = { ...person.value, ...updated }
    ElMessage.success('已更新')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.4 API-ORG-06') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

function open(item: TimelineItem): void {
  assets.setViewer(items.value, item.id)
  void router.push({ name: 'viewer', params: { id: item.id } })
}

onMounted(load)
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <el-button text :icon="ArrowLeft" @click="router.back()">返回</el-button>
      <div class="person-head">
        <div class="avatar">
          <img v-if="person?.coverUrl" :src="withToken(person.coverUrl)" :alt="person.name" />
          <el-icon v-else :size="26"><User /></el-icon>
        </div>
        <div>
          <h2 class="ca-page-title">{{ person?.name || '人物详情' }}</h2>
          <p class="ca-page-subtitle">{{ items.length }} 张照片</p>
        </div>
      </div>
      <div class="spacer" />
      <el-button :icon="Edit" @click="rename">命名</el-button>
    </div>

    <div v-if="loading" class="ca-card">
      <SkeletonGrid :rows="12" />
    </div>
    <div v-else-if="pending || !items.length" class="ca-card">
      <EmptyState
        :title="pending ? '人物资产接口待接入' : '该人物暂无照片'"
        :description="pending ? errorText : '聚类完成后，相关照片会出现在这里。'"
        icon="👤"
        :pending="pending"
        :error="pending ? errorText : ''"
        @retry="load"
      />
    </div>
    <PhotoGrid v-else :items="items" @open="open" />
  </div>
</template>

<style scoped>
.person-head {
  display: flex;
  align-items: center;
  gap: 12px;
}
.person-head .ca-page-title,
.person-head .ca-page-subtitle {
  margin: 0;
}
.avatar {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  overflow: hidden;
  background: #eef2ff;
  color: #a5b4fc;
  display: grid;
  place-items: center;
}
.avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.spacer {
  flex: 1;
}
</style>