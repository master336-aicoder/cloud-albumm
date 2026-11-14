<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const title = computed(() => (route.meta.title as string | undefined) ?? '分享相册')
</script>

<template>
  <div class="share-shell">
    <header class="share-header">
      <div class="brand">
        <div class="brand-mark">CA</div>
        <div class="brand-text">
          <b>CloudAlbum</b>
          <small>{{ title }}</small>
        </div>
      </div>
      <div class="spacer" />
      <span class="badge">免登录安全分享</span>
    </header>
    <main class="share-main">
      <router-view />
    </main>
    <footer class="share-footer">由 CloudAlbum 生成 · 请勿转发含隐私的链接</footer>
  </div>
</template>

<style scoped>
.share-shell {
  min-height: 100%;
  background: #0b1020;
  color: #e5e7eb;
  display: flex;
  flex-direction: column;
}
.share-header {
  height: 62px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  position: sticky;
  top: 0;
  z-index: 10;
  background: rgba(11, 16, 32, 0.9);
  backdrop-filter: blur(12px);
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
}
.brand-mark {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 800;
  background: linear-gradient(135deg, #6366f1, #22d3ee);
  color: #fff;
}
.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}
.brand-text b {
  font-size: 14px;
}
.brand-text small {
  font-size: 10px;
  color: #94a3b8;
}
.spacer {
  flex: 1;
}
.badge {
  font-size: 10px;
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(99, 102, 241, 0.2);
  color: #c7d2fe;
}
.share-main {
  flex: 1;
  width: 100%;
  max-width: 1200px;
  margin: 0 auto;
  padding: 28px 20px;
}
.share-footer {
  text-align: center;
  padding: 18px;
  font-size: 10px;
  color: #64748b;
}
@media (max-width: 767px) {
  .share-main {
    padding: 18px 12px;
  }
  .share-header {
    padding: 0 14px;
  }
}
</style>