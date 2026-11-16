<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Lock, Refresh, SwitchButton, User } from '@element-plus/icons-vue'
import type { SessionInfo } from '@/api/types'
import { authApi } from '@/api/modules/auth'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/utils/error'
import { formatDateTime, relativeTime } from '@/utils/format'

const auth = useAuthStore()
const router = useRouter()

const profile = reactive({
  displayName: '',
  email: '',
  timezone: 'Asia/Shanghai'
})
const savingProfile = ref(false)

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirm: ''
})
const savingPassword = ref(false)

const sessions = ref<SessionInfo[]>([])
const sessionsLoading = ref(false)

const currentSession = computed(() => sessions.value.find((item) => item.current))
const otherSessions = computed(() => sessions.value.filter((item) => !item.current))

function loadProfile(): void {
  profile.displayName = auth.user?.displayName ?? ''
  profile.email = auth.user?.email ?? ''
  profile.timezone = auth.user?.timezone ?? 'Asia/Shanghai'
}

async function saveProfile(): Promise<void> {
  savingProfile.value = true
  try {
    const updated = await authApi.updateProfile({
      displayName: profile.displayName,
      email: profile.email,
      timezone: profile.timezone
    })
    auth.user = updated
    loadProfile()
    ElMessage.success('资料已更新')
  } catch (error) {
    ElMessage.error(errorMessage(error, '保存资料失败'))
  } finally {
    savingProfile.value = false
  }
}

async function changePassword(): Promise<void> {
  if (!passwordForm.oldPassword || !passwordForm.newPassword) {
    ElMessage.warning('请输入当前口令与新口令')
    return
  }
  if (!/^(?=.*[A-Za-z])(?=.*\d).{10,128}$/.test(passwordForm.newPassword)) {
    ElMessage.warning('新口令至少 10 位，且同时包含字母与数字')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirm) {
    ElMessage.warning('两次输入的新口令不一致')
    return
  }
  savingPassword.value = true
  try {
    await authApi.updateProfile({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword
    })
    passwordForm.oldPassword = ''
    passwordForm.newPassword = ''
    passwordForm.confirm = ''
    ElMessage.success('口令已更新，其他会话仍保持登录')
  } catch (error) {
    ElMessage.error(errorMessage(error, '修改口令失败'))
  } finally {
    savingPassword.value = false
  }
}

async function loadSessions(): Promise<void> {
  sessionsLoading.value = true
  try {
    sessions.value = await authApi.sessions()
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载会话失败'))
  } finally {
    sessionsLoading.value = false
  }
}

async function revoke(session: SessionInfo): Promise<void> {
  try {
    await ElMessageBox.confirm(`远程注销会话 ${session.ip}？该设备将立即失去访问令牌。`, '远程注销', { type: 'warning' })
    await authApi.revokeSession(session.id)
    sessions.value = sessions.value.filter((item) => item.id !== session.id)
    ElMessage.success('已注销该会话')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '注销失败'))
  }
}

async function revokeOthers(): Promise<void> {
  if (!otherSessions.value.length) {
    ElMessage.info('没有其他会话')
    return
  }
  try {
    await ElMessageBox.confirm(`注销除当前设备外的 ${otherSessions.value.length} 个会话？`, '注销其他设备', { type: 'warning' })
    await authApi.revokeOtherSessions()
    await loadSessions()
    ElMessage.success('其他会话已注销')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '注销失败'))
  }
}

async function logout(): Promise<void> {
  await auth.logout()
  await router.replace('/login')
}

onMounted(() => {
  loadProfile()
  void loadSessions()
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">账户与安全</h2>
        <p class="ca-page-subtitle">个人资料、口令与会话管理；access 15 分钟 / refresh 7 天</p>
      </div>
      <div class="spacer" />
      <el-button :icon="SwitchButton" @click="logout">退出登录</el-button>
    </div>

    <div class="settings-grid">
      <section class="ca-card">
        <h3 class="ca-section-title"><el-icon><User /></el-icon> 个人资料</h3>
        <el-form label-position="top">
          <el-form-item label="用户名">
            <el-input :model-value="auth.user?.username" disabled />
          </el-form-item>
          <el-form-item label="显示名称">
            <el-input v-model="profile.displayName" maxlength="64" />
          </el-form-item>
          <el-form-item label="邮箱">
            <el-input v-model="profile.email" type="email" />
          </el-form-item>
          <el-form-item label="时区">
            <el-input v-model="profile.timezone" placeholder="Asia/Shanghai" />
          </el-form-item>
          <el-button type="primary" :loading="savingProfile" @click="saveProfile">保存资料</el-button>
        </el-form>
      </section>

      <section class="ca-card">
        <h3 class="ca-section-title"><el-icon><Lock /></el-icon> 修改口令</h3>
        <el-form label-position="top">
          <el-form-item label="当前口令">
            <el-input v-model="passwordForm.oldPassword" type="password" show-password autocomplete="current-password" />
          </el-form-item>
          <el-form-item label="新口令">
            <el-input v-model="passwordForm.newPassword" type="password" show-password autocomplete="new-password" />
          </el-form-item>
          <el-form-item label="确认新口令">
            <el-input v-model="passwordForm.confirm" type="password" show-password autocomplete="new-password" />
          </el-form-item>
          <el-button type="primary" :loading="savingPassword" @click="changePassword">更新口令</el-button>
        </el-form>
      </section>
    </div>

    <section class="ca-card sessions-card">
      <div class="session-head">
        <h3 class="ca-section-title"><el-icon><Lock /></el-icon> 登录会话</h3>
        <div class="spacer" />
        <el-button size="small" :icon="Refresh" :loading="sessionsLoading" @click="loadSessions">刷新</el-button>
        <el-button size="small" type="danger" plain :disabled="!otherSessions.length" @click="revokeOthers">注销其他设备</el-button>
      </div>
      <el-table :data="sessions" v-loading="sessionsLoading" size="small" empty-text="暂无会话">
        <el-table-column label="设备 / IP" min-width="180">
          <template #default="{ row }">
            <div class="session-ip">{{ row.ip }}</div>
            <div class="ca-muted ua">{{ row.userAgent }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.current" type="success" size="small">当前设备</el-tag>
            <el-tag v-else type="info" size="small">其他设备</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="登录时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="最近活跃" width="140">
          <template #default="{ row }">{{ relativeTime(row.lastSeenAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button v-if="!row.current" link type="danger" size="small" @click="revoke(row)">远程注销</el-button>
            <span v-else class="ca-muted small">—</span>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.settings-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}
.sessions-card {
  margin-bottom: 20px;
}
.session-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.session-head .ca-section-title {
  margin: 0;
}
.session-ip {
  font-size: 12px;
  font-family: ui-monospace, monospace;
}
.ua {
  font-size: 10px;
  max-width: 420px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.spacer {
  flex: 1;
}
.small {
  font-size: 10px;
}
@media (max-width: 767px) {
  .settings-grid {
    grid-template-columns: 1fr;
  }
}
</style>