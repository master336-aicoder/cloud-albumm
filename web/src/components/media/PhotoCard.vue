<script setup lang="ts">
import { computed } from 'vue'
import type { TimelineItem } from '@/api/types'
import { aspectRatio, formatDate, formatDuration } from '@/utils/format'
import LazyImage from './LazyImage.vue'

const props = defineProps<{
  item: TimelineItem
  selectable?: boolean
  selected?: boolean
}>()

const emit = defineEmits<{ open: [item: TimelineItem]; toggle: [id: number] }>()

const ratio = computed(() => aspectRatio(props.item.w, props.item.h))
const label = computed(() =>
  props.item.takenAt ? `${formatDate(props.item.takenAt)} 的照片` : `资产 ${props.item.id}`
)
const duration = computed(() => formatDuration(props.item.videoMs))

function activate(): void {
  if (props.selectable) emit('toggle', props.item.id)
  else emit('open', props.item)
}
</script>

<template>
  <div
    class="ca-photo-card"
    :class="{ 'is-selected': selected, 'is-selectable': selectable }"
    role="button"
    tabindex="0"
    :aria-label="label"
    :aria-pressed="selectable ? Boolean(selected) : undefined"
    @click="activate"
    @dblclick="emit('open', item)"
    @keydown.enter.prevent="emit('open', item)"
    @keydown.space.prevent="emit('toggle', item.id)"
  >
    <LazyImage :src="item.th" :alt="label" :placeholder="item.ph" :ratio="ratio" />
    <span v-if="item.type === 'video'" class="ca-photo-badge">
      <span aria-hidden="true">▶</span>
      <span v-if="duration">{{ duration }}</span>
    </span>
    <span v-else-if="item.type === 'live'" class="ca-photo-badge">实况</span>
    <span v-if="item.fav" class="ca-photo-fav" title="已收藏">★</span>
    <span v-if="selectable" class="ca-photo-check" :class="{ checked: selected }" aria-hidden="true">
      {{ selected ? '✓' : '' }}
    </span>
    <span class="ca-photo-meta">{{ item.takenAt ? formatDate(item.takenAt) : '未知时间' }}</span>
  </div>
</template>

<style scoped>
.ca-photo-card {
  position: relative;
  overflow: hidden;
  border-radius: 10px;
  background: #e5e7eb;
  cursor: pointer;
  transform: translateZ(0);
  transition: transform 0.16s ease, box-shadow 0.16s ease;
  outline: none;
}
.ca-photo-card:hover,
.ca-photo-card:focus-visible {
  transform: translateY(-2px);
  box-shadow: 0 10px 24px rgba(15, 23, 42, 0.14);
}
.ca-photo-card:focus-visible {
  box-shadow: 0 0 0 3px rgba(79, 70, 229, 0.45);
}
.ca-photo-card.is-selected {
  box-shadow: 0 0 0 3px var(--ca-brand) inset, 0 0 0 1px var(--ca-brand);
}
.ca-photo-badge {
  position: absolute;
  top: 8px;
  left: 8px;
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 2px 7px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.66);
  color: #fff;
  font-size: 11px;
  backdrop-filter: blur(4px);
}
.ca-photo-fav {
  position: absolute;
  top: 8px;
  right: 8px;
  color: #fbbf24;
  font-size: 16px;
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.4);
}
.ca-photo-check {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: 1.5px solid rgba(255, 255, 255, 0.9);
  background: rgba(15, 23, 42, 0.28);
  color: #fff;
  font-size: 12px;
  display: grid;
  place-items: center;
  backdrop-filter: blur(4px);
}
.ca-photo-check.checked {
  background: var(--ca-brand);
  border-color: var(--ca-brand);
}
.ca-photo-meta {
  position: absolute;
  left: 8px;
  bottom: 8px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.62);
  color: #fff;
  font-size: 11px;
  backdrop-filter: blur(4px);
  opacity: 0;
  transition: opacity 0.16s ease;
}
.ca-photo-card:hover .ca-photo-meta,
.ca-photo-card:focus-visible .ca-photo-meta {
  opacity: 1;
}
@media (hover: none) {
  .ca-photo-meta {
    opacity: 1;
  }
}
</style>