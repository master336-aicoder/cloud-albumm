<script setup lang="ts">
import type { TimelineItem } from '@/api/types'
import PhotoCard from './PhotoCard.vue'
import { useUiStore } from '@/stores/ui'

defineProps<{
  items: TimelineItem[]
  selectable?: boolean
  selectedIds?: number[]
}>()

const emit = defineEmits<{ open: [item: TimelineItem]; toggle: [id: number] }>()
const ui = useUiStore()
</script>

<template>
  <div class="ca-grid" :class="ui.density === 'compact' ? 'ca-grid--compact' : ''">
    <PhotoCard
      v-for="item in items"
      :key="item.id"
      :item="item"
      :selectable="selectable"
      :selected="selectedIds?.includes(item.id)"
      @open="emit('open', $event)"
      @toggle="emit('toggle', $event)"
    />
  </div>
</template>