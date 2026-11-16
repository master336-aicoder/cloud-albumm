<script setup lang="ts">
import { ref } from 'vue'
import type { TreeNode } from './types'

defineOptions({ name: 'TreeNodeRow' })

const props = defineProps<{ node: TreeNode; level: number }>()
const emit = defineEmits<{ select: [node: TreeNode] }>()
const open = ref(props.level < 1)

function toggle(): void {
  if (props.node.children?.length) {
    open.value = !open.value
  }
  emit('select', props.node)
}
</script>

<template>
  <div class="tree-row" :style="{ paddingLeft: `${level * 16 + 8}px` }" @click="toggle">
    <span class="caret" v-if="node.children?.length">{{ open ? '▾' : '▸' }}</span>
    <span class="caret" v-else>·</span>
    <span class="icon">{{ node.type === 'album' ? '▣' : node.type === 'tag' ? '#' : '▤' }}</span>
    <span class="label">{{ node.label }}</span>
  </div>
  <template v-if="open">
    <TreeNodeRow
      v-for="child in node.children"
      :key="child.id"
      :node="child"
      :level="level + 1"
      @select="emit('select', $event)"
    />
  </template>
</template>

<style scoped>
.tree-row {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
  color: #374151;
}
.tree-row:hover {
  background: #eef2ff;
}
.caret {
  width: 12px;
  color: #9ca3af;
  font-size: 11px;
}
.icon {
  color: var(--ca-brand);
  font-size: 12px;
}
.label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>