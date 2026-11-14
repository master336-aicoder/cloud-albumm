<script setup lang="ts">
defineProps<{ rows?: number; columns?: number }>()
</script>

<template>
  <div class="skeleton-grid" :style="{ gridTemplateColumns: `repeat(auto-fill, minmax(140px, 1fr))` }">
    <div v-for="index in (rows ?? 12)" :key="index" class="skeleton-cell">
      <el-skeleton animated>
        <template #template>
          <el-skeleton-item variant="image" class="skeleton-image" />
          <el-skeleton-item variant="text" style="width: 55%; margin-top: 10px" />
        </template>
      </el-skeleton>
    </div>
  </div>
</template>

<style scoped>
.skeleton-grid {
  display: grid;
  gap: 12px;
}
.skeleton-cell {
  min-width: 0;
}
.skeleton-image {
  width: 100%;
  aspect-ratio: 4 / 3;
  border-radius: 10px;
}
</style>