<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, User } from '@element-plus/icons-vue'
import type { AclGrant, GroupInfo, GroupMember, QuotaInfo, User as UserDto } from '@/api/types'
import { aclApi, groupApi, quotaApi, userApi } from '@/api/modules/auth'
import { useAuthStore } from '@/stores/auth'
import EmptyState from '@/components/common/EmptyState.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatBytes } from '@/utils/format'

const auth = useAuthStore()
const activeTab = ref<'users' | 'groups' | 'acl'>('users')

const users = ref<UserDto[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')

const groups = ref<GroupInfo[]>([])
const groupsLoading = ref(false)
const groupsPending = ref(false)
const groupsError = ref('')
const groupDialog = ref(false)
const groupForm = reactive({ name: '', description: '' })
const membersVisible = ref(false)
const membersGroup = ref<GroupInfo | null>(null)
const members = ref<GroupMember[]>([])
const membersLoading = ref(false)
const memberDialog = ref(false)
const memberForm = reactive({ userId: undefined as number | undefined, role: 'VIEWER' })

const acls = ref<AclGrant[]>([])
const aclsLoading = ref(false)
const aclsPending = ref(false)
const aclsError = ref('')
const grantDialog = ref(false)
const grantForm = reactive({
  subjectType: 'USER' as 'USER' | 'GROUP',
  subjectId: 1,
  resourceType: 'LIBRARY' as 'LIBRARY' | 'ALBUM' | 'ASSET',
  resourceId: 1,
  permission: 'VIEW'
})

const userDialog = ref(false)
const editingUser = ref<UserDto | null>(null)
const userForm = reactive({
  username: '',
  password: '',
  displayName: '',
  email: '',
  role: 'VIEWER',
  status: 'ACTIVE',
  timezone: 'Asia/Shanghai',
  resetPassword: ''
})
const userSubmitting = ref(false)

const quotaDialog = ref(false)
const quotaUser = ref<UserDto | null>(null)
const quota = ref<QuotaInfo | null>(null)
const quotaLoading = ref(false)
const quotaForm = reactive({ quotaAssets: undefined as number | undefined, quotaBytes: undefined as number | undefined })

const roleOptions = ['OWNER', 'ADMIN', 'EDITOR', 'VIEWER', 'GUEST']
const canManage = computed(() => auth.can('MANAGE_USER'))

function roleType(role: string): 'danger' | 'warning' | 'success' | 'info' | 'primary' {
  if (role === 'OWNER') return 'danger'
  if (role === 'ADMIN') return 'warning'
  if (role === 'EDITOR') return 'primary'
  if (role === 'VIEWER') return 'success'
  return 'info'
}

async function loadUsers(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  try {
    const result = await userApi.list({ page: page.value, size: size.value })
    users.value = result.items
    total.value = result.total
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.1 API-ACC-11/12') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

function openCreateUser(): void {
  editingUser.value = null
  Object.assign(userForm, {
    username: '',
    password: '',
    displayName: '',
    email: '',
    role: 'VIEWER',
    status: 'ACTIVE',
    timezone: 'Asia/Shanghai',
    resetPassword: ''
  })
  userDialog.value = true
}

function openEditUser(user: UserDto): void {
  editingUser.value = user
  Object.assign(userForm, {
    username: user.username,
    password: '',
    displayName: user.displayName,
    email: user.email ?? '',
    role: user.role,
    status: user.status ?? 'ACTIVE',
    timezone: user.timezone || 'Asia/Shanghai',
    resetPassword: ''
  })
  userDialog.value = true
}

async function submitUser(): Promise<void> {
  if (!userForm.username.trim()) {
    ElMessage.warning('请输入用户名')
    return
  }
  if (!editingUser.value && !userForm.password) {
    ElMessage.warning('请输入初始口令')
    return
  }
  userSubmitting.value = true
  try {
    if (editingUser.value) {
      const updated = await userApi.update(editingUser.value.id, {
        displayName: userForm.displayName,
        email: userForm.email,
        role: userForm.role,
        status: userForm.status,
        timezone: userForm.timezone,
        resetPassword: userForm.resetPassword || undefined
      })
      const index = users.value.findIndex((item) => item.id === updated.id)
      if (index >= 0) users.value.splice(index, 1, updated)
      ElMessage.success('用户已更新')
    } else {
      const created = await userApi.create({
        username: userForm.username.trim(),
        password: userForm.password,
        displayName: userForm.displayName || userForm.username,
        email: userForm.email,
        role: userForm.role,
        timezone: userForm.timezone
      })
      users.value.unshift(created)
      total.value += 1
      ElMessage.success('用户已创建')
    }
    userDialog.value = false
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-11/12') ?? '')
    else ElMessage.error(errorMessage(error))
  } finally {
    userSubmitting.value = false
  }
}

async function removeUser(user: UserDto): Promise<void> {
  if (user.id === auth.user?.id) {
    ElMessage.warning('不能删除当前登录账号')
    return
  }
  const transferTo = users.value.find((item) => item.role === 'OWNER' && item.id !== user.id)?.id
  try {
    await ElMessageBox.confirm(
      transferTo ? `删除用户「${user.username}」？资产将移交给 OWNER #${transferTo}。` : `删除用户「${user.username}」？`,
      '删除用户',
      { type: 'warning' }
    )
    await userApi.remove(user.id, transferTo ? 'TRANSFER' : 'PURGE', transferTo)
    users.value = users.value.filter((item) => item.id !== user.id)
    total.value = Math.max(0, total.value - 1)
    ElMessage.success('用户已删除')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-12') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function openQuota(user: UserDto): Promise<void> {
  quotaUser.value = user
  quotaDialog.value = true
  quotaLoading.value = true
  quota.value = null
  try {
    quota.value = await quotaApi.get(user.id)
    quotaForm.quotaAssets = quota.value.quotaAssets ?? undefined
    quotaForm.quotaBytes = quota.value.quotaBytes ?? undefined
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-15') ?? '')
    else ElMessage.error(errorMessage(error))
  } finally {
    quotaLoading.value = false
  }
}

async function saveQuota(): Promise<void> {
  if (!quotaUser.value) return
  try {
    quota.value = await quotaApi.update(quotaUser.value.id, {
      quotaAssets: quotaForm.quotaAssets ?? null,
      quotaBytes: quotaForm.quotaBytes ?? null
    })
    ElMessage.success('配额已更新')
    quotaDialog.value = false
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-15') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function loadGroups(): Promise<void> {
  groupsLoading.value = true
  groupsPending.value = false
  groupsError.value = ''
  try {
    groups.value = await groupApi.list()
  } catch (error) {
    if (isContractPending(error)) {
      groupsPending.value = true
      groupsError.value = contractHint(error, '§7.1 API-ACC-13') ?? ''
    } else {
      groupsError.value = errorMessage(error)
    }
  } finally {
    groupsLoading.value = false
  }
}

async function createGroup(): Promise<void> {
  if (!groupForm.name.trim()) {
    ElMessage.warning('请输入组名称')
    return
  }
  try {
    const created = await groupApi.create({ name: groupForm.name.trim(), description: groupForm.description })
    groups.value.unshift(created)
    groupDialog.value = false
    ElMessage.success('家庭组已创建')
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-13') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function openMembers(group: GroupInfo): Promise<void> {
  membersGroup.value = group
  membersVisible.value = true
  membersLoading.value = true
  try {
    members.value = await groupApi.members(group.id)
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-13') ?? '')
    else ElMessage.error(errorMessage(error))
    members.value = []
  } finally {
    membersLoading.value = false
  }
}

async function addMember(): Promise<void> {
  if (!membersGroup.value || !memberForm.userId) {
    ElMessage.warning('请选择用户')
    return
  }
  try {
    await groupApi.addMember(membersGroup.value.id, { userId: memberForm.userId, role: memberForm.role })
    memberDialog.value = false
    await openMembers(membersGroup.value)
    ElMessage.success('成员已添加')
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-13') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function removeMember(member: GroupMember): Promise<void> {
  if (!membersGroup.value) return
  try {
    await groupApi.removeMember(membersGroup.value.id, member.userId)
    members.value = members.value.filter((item) => item.userId !== member.userId)
    ElMessage.success('成员已移除')
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-13') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function loadAcls(): Promise<void> {
  aclsLoading.value = true
  aclsPending.value = false
  aclsError.value = ''
  try {
    acls.value = await aclApi.list()
  } catch (error) {
    if (isContractPending(error)) {
      aclsPending.value = true
      aclsError.value = contractHint(error, '§7.1 API-ACC-14') ?? ''
    } else {
      aclsError.value = errorMessage(error)
    }
  } finally {
    aclsLoading.value = false
  }
}

async function createGrant(): Promise<void> {
  try {
    const created = await aclApi.create({ ...grantForm })
    acls.value.unshift(created)
    grantDialog.value = false
    ElMessage.success('授权已添加')
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-14') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

async function removeGrant(grant: AclGrant): Promise<void> {
  try {
    await aclApi.remove(grant.id)
    acls.value = acls.value.filter((item) => item.id !== grant.id)
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.1 API-ACC-14') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

watch(activeTab, (tab) => {
  if (tab === 'groups' && !groups.value.length) void loadGroups()
  if (tab === 'acl' && !acls.value.length) void loadAcls()
})

onMounted(loadUsers)
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">用户与权限</h2>
        <p class="ca-page-subtitle">用户、家庭组、资源级 ACL 与配额；默认拒绝，OWNER/ADMIN 短路</p>
      </div>
      <div class="spacer" />
      <el-button :icon="Refresh" :loading="loading" @click="loadUsers">刷新</el-button>
      <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreateUser">新建用户</el-button>
    </div>

    <el-tabs v-model="activeTab">
      <el-tab-pane label="用户" name="users">
        <el-alert v-if="pending" class="tab-alert" type="warning" :closable="false" show-icon title="用户接口待接入" :description="errorText" />
        <div v-else-if="errorText" class="tab-alert">
          <EmptyState title="加载用户失败" :description="errorText" icon="👥" :error="errorText" @retry="loadUsers" />
        </div>
        <div class="ca-card table-card">
          <el-table :data="users" v-loading="loading" empty-text="暂无用户">
            <el-table-column label="用户" min-width="180">
              <template #default="{ row }">
                <div class="user-line">
                  <span class="avatar">{{ (row.displayName || row.username).slice(0, 1).toUpperCase() }}</span>
                  <div>
                    <div class="user-name">{{ row.displayName || row.username }}</div>
                    <div class="ca-muted small">@{{ row.username }}</div>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="email" label="邮箱" min-width="160" show-overflow-tooltip />
            <el-table-column label="角色" width="110">
              <template #default="{ row }">
                <el-tag :type="roleType(row.role)" size="small">{{ row.role }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="(row.status ?? 'ACTIVE') === 'ACTIVE' ? 'success' : 'info'" size="small">{{ row.status ?? 'ACTIVE' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="权限位" min-width="200">
              <template #default="{ row }">
                <div class="perm-chips">
                  <span v-for="perm in row.permissions" :key="perm" class="perm-chip">{{ perm }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="timezone" label="时区" width="130" />
            <el-table-column label="操作" width="220" fixed="right" class-name="ca-op-col">
              <template #default="{ row }">
                <el-button link size="small" @click="openEditUser(row)">编辑</el-button>
                <el-button link size="small" @click="openQuota(row)">配额</el-button>
                <el-button link type="danger" size="small" :disabled="row.id === auth.user?.id" @click="removeUser(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination v-model:current-page="page" :page-size="size" :total="total" layout="prev, pager, next" background @current-change="loadUsers" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="家庭组" name="groups">
        <el-alert v-if="groupsPending" class="tab-alert" type="warning" :closable="false" show-icon title="家庭组接口待接入" :description="groupsError" />
        <div class="ca-toolbar">
          <el-button :icon="Refresh" :loading="groupsLoading" @click="loadGroups">刷新</el-button>
          <el-button type="primary" :icon="Plus" @click="groupForm.name = ''; groupForm.description = ''; groupDialog = true">新建家庭组</el-button>
        </div>
        <div class="ca-card table-card">
          <el-table :data="groups" v-loading="groupsLoading" empty-text="暂无家庭组">
            <el-table-column prop="name" label="名称" min-width="180" />
            <el-table-column prop="description" label="描述" min-width="220" show-overflow-tooltip />
            <el-table-column prop="memberCount" label="成员数" width="100" />
            <el-table-column label="操作" width="130" fixed="right" class-name="ca-op-col">
              <template #default="{ row }">
                <el-button link size="small" @click="openMembers(row)">成员</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane label="资源 ACL" name="acl">
        <el-alert v-if="aclsPending" class="tab-alert" type="warning" :closable="false" show-icon title="ACL 接口待接入" :description="aclsError" />
        <div class="ca-toolbar">
          <el-button :icon="Refresh" :loading="aclsLoading" @click="loadAcls">刷新</el-button>
          <el-button type="primary" :icon="Plus" @click="grantDialog = true">新增授权</el-button>
        </div>
        <div class="ca-card table-card">
          <el-table :data="acls" v-loading="aclsLoading" empty-text="暂无授权记录">
            <el-table-column prop="subjectType" label="主体类型" width="100" />
            <el-table-column label="主体" min-width="140">
              <template #default="{ row }">{{ row.subjectName || `#${row.subjectId}` }}</template>
            </el-table-column>
            <el-table-column prop="resourceType" label="资源类型" width="110" />
            <el-table-column label="资源" min-width="140">
              <template #default="{ row }">{{ row.resourceName || `#${row.resourceId}` }}</template>
            </el-table-column>
            <el-table-column prop="permission" label="权限" width="130" />
            <el-table-column label="操作" width="110" fixed="right" class-name="ca-op-col">
              <template #default="{ row }">
                <el-button link type="danger" size="small" @click="removeGrant(row)">撤销</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="userDialog" :title="editingUser ? '编辑用户' : '新建用户'" width="520px">
      <el-form label-width="92px" label-position="left">
        <el-form-item label="用户名" required>
          <el-input v-model="userForm.username" :disabled="Boolean(editingUser)" maxlength="64" />
        </el-form-item>
        <el-form-item v-if="!editingUser" label="初始口令" required>
          <el-input v-model="userForm.password" type="password" show-password placeholder="至少 10 位，含字母与数字" />
        </el-form-item>
        <el-form-item label="显示名称">
          <el-input v-model="userForm.displayName" maxlength="64" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="userForm.email" type="email" />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="userForm.role" style="width: 100%">
            <el-option v-for="role in roleOptions" :key="role" :label="role" :value="role" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="editingUser" label="状态">
          <el-select v-model="userForm.status" style="width: 100%">
            <el-option label="正常" value="ACTIVE" />
            <el-option label="禁用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="时区">
          <el-input v-model="userForm.timezone" placeholder="Asia/Shanghai" />
        </el-form-item>
        <el-form-item v-if="editingUser" label="重置口令">
          <el-input v-model="userForm.resetPassword" type="password" show-password placeholder="留空则不修改" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="userDialog = false">取消</el-button>
        <el-button type="primary" :loading="userSubmitting" @click="submitUser">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="quotaDialog" title="用户配额" width="460px">
      <div v-loading="quotaLoading">
        <el-form label-width="100px" label-position="left">
          <el-form-item label="资产数上限">
            <el-input-number v-model="quotaForm.quotaAssets" :min="0" controls-position="right" placeholder="空=不限" />
          </el-form-item>
          <el-form-item label="存储字节上限">
            <el-input-number v-model="quotaForm.quotaBytes" :min="0" controls-position="right" placeholder="空=不限" />
            <div class="form-tip">{{ quota ? `已用 ${formatBytes(quota.usedBytes)} / ${quota.usedAssets} 项` : '' }}</div>
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button @click="quotaDialog = false">取消</el-button>
        <el-button type="primary" @click="saveQuota">保存配额</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="groupDialog" title="新建家庭组" width="420px">
      <el-form label-width="80px" label-position="left">
        <el-form-item label="名称" required><el-input v-model="groupForm.name" maxlength="64" /></el-form-item>
        <el-form-item label="描述"><el-input v-model="groupForm.description" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="groupDialog = false">取消</el-button>
        <el-button type="primary" @click="createGroup">创建</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="membersVisible" :title="`成员 · ${membersGroup?.name ?? ''}`" size="520px">
      <div class="ca-toolbar">
        <el-button type="primary" size="small" :icon="Plus" @click="memberDialog = true">添加成员</el-button>
        <div class="spacer" />
        <el-button size="small" :icon="Refresh" @click="membersGroup && openMembers(membersGroup)">刷新</el-button>
      </div>
      <el-table :data="members" v-loading="membersLoading" size="small" empty-text="暂无成员">
        <el-table-column label="用户" min-width="150">
          <template #default="{ row }">{{ row.displayName || row.username }}</template>
        </el-table-column>
        <el-table-column prop="role" label="组内角色" width="110" />
        <el-table-column label="操作" width="100" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button link type="danger" size="small" @click="removeMember(row)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-dialog v-model="memberDialog" title="添加成员" width="360px" append-to-body>
        <el-form label-width="80px" label-position="left">
          <el-form-item label="用户">
            <el-select v-model="memberForm.userId" placeholder="选择用户" style="width: 100%" filterable>
              <el-option v-for="user in users" :key="user.id" :label="`${user.displayName || user.username}（${user.role}）`" :value="user.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="角色">
            <el-select v-model="memberForm.role" style="width: 100%">
              <el-option label="EDITOR" value="EDITOR" />
              <el-option label="VIEWER" value="VIEWER" />
            </el-select>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="memberDialog = false">取消</el-button>
          <el-button type="primary" @click="addMember">添加</el-button>
        </template>
      </el-dialog>
    </el-drawer>

    <el-dialog v-model="grantDialog" title="新增资源授权" width="480px">
      <el-form label-width="96px" label-position="left">
        <el-form-item label="主体类型">
          <el-radio-group v-model="grantForm.subjectType">
            <el-radio-button value="USER">用户</el-radio-button>
            <el-radio-button value="GROUP">家庭组</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="主体 ID">
          <el-input-number v-model="grantForm.subjectId" :min="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="grantForm.resourceType" style="width: 100%">
            <el-option label="LIBRARY" value="LIBRARY" />
            <el-option label="ALBUM" value="ALBUM" />
            <el-option label="ASSET" value="ASSET" />
          </el-select>
        </el-form-item>
        <el-form-item label="资源 ID">
          <el-input-number v-model="grantForm.resourceId" :min="1" controls-position="right" />
        </el-form-item>
        <el-form-item label="权限">
          <el-select v-model="grantForm.permission" style="width: 100%">
            <el-option label="VIEW" value="VIEW" />
            <el-option label="DOWNLOAD" value="DOWNLOAD" />
            <el-option label="EDIT_META" value="EDIT_META" />
            <el-option label="DELETE_ASSET" value="DELETE_ASSET" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="grantDialog = false">取消</el-button>
        <el-button type="primary" @click="createGrant">授权</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.tab-alert {
  margin-bottom: 12px;
}
.table-card {
  padding: 6px;
}
.user-line {
  display: flex;
  align-items: center;
  gap: 8px;
}
.avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: #eef2ff;
  color: var(--ca-brand);
  display: grid;
  place-items: center;
  font-size: 11px;
  font-weight: 800;
  flex-shrink: 0;
}
.user-name {
  font-size: 13px;
  font-weight: 600;
}
.small {
  font-size: 10px;
}
.perm-chips {
  display: flex;
  gap: 3px;
  flex-wrap: wrap;
}
.perm-chip {
  font-size: 9px;
  padding: 1px 5px;
  border-radius: 4px;
  background: #f1f5f9;
  color: #475569;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 10px;
}
.form-tip {
  font-size: 11px;
  color: var(--ca-muted);
  margin-top: 4px;
}
.spacer {
  flex: 1;
}
</style>