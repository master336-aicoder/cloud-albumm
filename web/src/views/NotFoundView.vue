<script setup lang="ts">
import { useRouter } from 'vue-router'
const router = useRouter()
</script>

<template>
  <div class="notfound-shell">
    <div class="notfound-card">
      <div class="code">404</div>
      <h1>页面不存在</h1>
      <p class="ca-muted">链接可能已失效，或资源已被移动、删除。</p>
      <el-button type="primary" @click="router.push('/')">回到时间轴</el-button>
    </div>
  </div>
</template>

<style scoped>
.notfound-shell {
  min-height: 100%;
  display: grid;
  place-items: center;
  padding: 24px;
}
.notfound-card {
  text-align: center;
}
.code {
  font-size: 74px;
  font-weight: 900;
  line-height: 1;
  background: linear-gradient(135deg, #6366f1, #22d3ee);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}
h1 {
  margin: 10px 0 4px;
  font-size: 22px;
}
p {
  margin: 0 0 18px;
}
</style>