<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import QRCode from 'qrcode'
import { ElMessage } from 'element-plus'
import { CopyDocument } from '@element-plus/icons-vue'

const props = defineProps<{ url: string; title?: string }>()

const dialog = ref(false)
const qr = ref('')

async function render(): Promise<void> {
  if (!props.url) return
  try {
    qr.value = await QRCode.toDataURL(props.url, { width: 240, margin: 1, color: { dark: '#0f172a', light: '#ffffff' } })
  } catch {
    qr.value = ''
  }
}

async function copy(): Promise<void> {
  try {
    await navigator.clipboard.writeText(props.url)
    ElMessage.success('链接已复制')
  } catch {
    ElMessage.warning('浏览器拒绝了剪贴板权限，请手动复制')
  }
}

function open(): void {
  dialog.value = true
  void render()
}

const filename = computed(() => (props.title ? `${props.title}-分享二维码` : '分享二维码'))

watch(() => props.url, () => {
  if (dialog.value) void render()
})
</script>

<template>
  <span class="link-box">
    <el-button link type="primary" size="small" :icon="CopyDocument" @click="copy">复制</el-button>
    <el-button link size="small" @click="open">二维码</el-button>
    <el-dialog v-model="dialog" :title="title ? `分享：${title}` : '分享链接'" width="400px" append-to-body>
      <div class="qr-wrap">
        <img v-if="qr" :src="qr" :alt="filename" width="240" height="240" />
        <el-skeleton v-else :rows="4" animated />
        <el-input :model-value="url" readonly>
          <template #append>
            <el-button :icon="CopyDocument" @click="copy">复制</el-button>
          </template>
        </el-input>
        <p class="ca-muted">二维码包含分享令牌，请勿公开传播。</p>
      </div>
    </el-dialog>
  </span>
</template>

<style scoped>
.link-box {
  display: inline-flex;
  align-items: center;
}
.qr-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
}
.qr-wrap img {
  border-radius: 8px;
  background: #fff;
}
.qr-wrap p {
  font-size: 11px;
  margin: 0;
}
</style>