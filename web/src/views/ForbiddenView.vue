<script setup lang="ts">
import { useRouter } from 'vue-router'
const router = useRouter()
</script>

<template>
  <div class="ca-page">
    <div class="ca-card">
      <el-result icon="warning" title="403 · 没有访问权限" sub-title="当前账号缺少该页面所需的权限位。如需访问，请联系 OWNER 或管理员调整角色。">
        <template #extra>
          <el-button @click="router.back()">返回上一页</el-button>
          <el-button type="primary" @click="router.push('/')">回到时间轴</el-button>
        </template>
      </el-result>
    </div>
  </div>
</template>