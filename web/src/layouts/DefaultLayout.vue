<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Collection,
  Connection,
  CopyDocument,
  DataLine,
  Expand,
  Files,
  Fold,
  FolderOpened,
  Lock,
  MapLocation,
  Monitor,
  Picture,
  Search,
  Setting,
  Share,
  UploadFilled,
  User
} from '@element-plus/icons-vue'
import TaskDrawer from '@/components/common/TaskDrawer.vue'
import UploadDrawer from '@/components/common/UploadDrawer.vue'
import OfflineBanner from '@/components/common/OfflineBanner.vue'
import ConnectionBadge from '@/components/desktop/ConnectionBadge.vue'
import DesktopDropHandler from '@/components/desktop/DesktopDropHandler.vue'
import DesktopWatcherBridge from '@/components/desktop/DesktopWatcherBridge.vue'
import { isDesktop } from '@/desktop/bridge'
import { clearDeviceSession } from '@/desktop/deviceSession'
import { useAuthStore } from '@/stores/auth'
import { useEventStream } from '@/composables/useEventStream'
import { useLibraryStore } from '@/stores/library'
import { useTaskStore } from '@/stores/task'
import { useUiStore } from '@/stores/ui'

const auth = useAuthStore()
const library = useLibraryStore()
const task = useTaskStore()
const ui = useUiStore()
const route = useRoute()
const router = useRouter()

const asideWidth = computed(() => (ui.sidebarCollapsed ? '64px' : '224px'))
const explorerPath = computed(() => (library.currentId ? `/libraries/${library.currentId}/explorer` : '/'))
const pageTitle = computed(() => (route.meta.title as string | undefined) ?? 'CloudAlbum')

const canManageStorage = computed(() => auth.canAny('MANAGE_STORAGE', 'MANAGE_SYSTEM'))
const canManageUsers = computed(() => auth.can('MANAGE_USER'))
const canManageSystem = computed(() => auth.can('MANAGE_SYSTEM'))

let taskTimer: number | undefined

function onTaskEvent(): void {
  if (taskTimer) window.clearTimeout(taskTimer)
  taskTimer = window.setTimeout(() => void task.load(), 700)
}

function onAssetEvent(): void {
  window.dispatchEvent(new CustomEvent('ca:assets-changed'))
}

useEventStream({
  onTask: onTaskEvent,
  onAsset: onAssetEvent,
  onLibrary: () => void library.load()
})

let trayUnlisten: (() => void) | null = null

onMounted(async () => {
  void library.load()
  task.startPolling(10000)
  if (isDesktop) {
    const { onEvent } = await import('@/desktop/bridge')
    trayUnlisten = await onEvent<string>('tray://navigate', (path) => {
      if (path) void router.push(path)
    })
  }
})

onBeforeUnmount(() => {
  task.stopPolling()
  if (taskTimer) window.clearTimeout(taskTimer)
  trayUnlisten?.()
})

async function logout(): Promise<void> {
  await auth.logout()
  if (isDesktop) {
    await clearDeviceSession()
    await router.replace('/connect')
    return
  }
  await router.replace('/login')
}

function openUpload(): void {
  ui.openUploadDrawer()
}

function submitSearch(value: string): void {
  const q = value.trim()
  if (q) void router.push({ name: 'search', query: { q } })
}
</script>

<template>
  <div class="app-shell">
    <OfflineBanner />
    <el-container class="app-body">
      <el-aside :width="asideWidth" class="app-aside">
        <div class="brand" @click="router.push('/')">
          <div class="brand-mark">CA</div>
          <span v-if="!ui.sidebarCollapsed" class="brand-name">CloudAlbum</span>
        </div>
        <nav class="nav" aria-label="主导航">
          <el-menu :default-active="route.path" router :collapse="ui.sidebarCollapsed" class="nav-menu">
            <el-menu-item index="/">
              <el-icon><Picture /></el-icon>
              <template #title>时间轴</template>
            </el-menu-item>
            <el-menu-item :index="explorerPath">
              <el-icon><FolderOpened /></el-icon>
              <template #title>目录浏览</template>
            </el-menu-item>
            <el-menu-item index="/albums">
              <el-icon><Collection /></el-icon>
              <template #title>相册</template>
            </el-menu-item>
            <el-menu-item index="/people">
              <el-icon><User /></el-icon>
              <template #title>人物</template>
            </el-menu-item>
            <el-menu-item index="/map">
              <el-icon><MapLocation /></el-icon>
              <template #title>地图</template>
            </el-menu-item>
            <el-menu-item index="/search">
              <el-icon><Search /></el-icon>
              <template #title>搜索</template>
            </el-menu-item>
            <el-menu-item index="/shares">
              <el-icon><Share /></el-icon>
              <template #title>分享</template>
            </el-menu-item>
            <el-menu-item index="/duplicates">
              <el-icon><CopyDocument /></el-icon>
              <template #title>重复照片</template>
            </el-menu-item>
            <el-sub-menu index="settings">
              <template #title>
                <el-icon><Setting /></el-icon>
                <span>设置</span>
              </template>
              <el-menu-item v-if="canManageStorage" index="/settings/storage">
                <el-icon><Files /></el-icon>
                <template #title>存储设置</template>
              </el-menu-item>
              <el-menu-item index="/settings/libraries">
                <el-icon><Collection /></el-icon>
                <template #title>媒体库</template>
              </el-menu-item>
              <el-menu-item v-if="canManageUsers" index="/settings/users">
                <el-icon><User /></el-icon>
                <template #title>用户与权限</template>
              </el-menu-item>
              <el-menu-item v-if="canManageUsers" index="/settings/devices">
                <el-icon><Connection /></el-icon>
                <template #title>设备配对</template>
              </el-menu-item>
              <el-menu-item index="/settings/security">
                <el-icon><Lock /></el-icon>
                <template #title>账户与安全</template>
              </el-menu-item>
              <el-menu-item v-if="isDesktop" index="/settings/desktop">
                <el-icon><Monitor /></el-icon>
                <template #title>桌面设置</template>
              </el-menu-item>
              <el-menu-item v-if="canManageSystem" index="/settings/system">
                <el-icon><DataLine /></el-icon>
                <template #title>系统设置</template>
              </el-menu-item>
            </el-sub-menu>
            <el-menu-item index="/tasks">
              <el-icon><DataLine /></el-icon>
              <template #title>任务中心</template>
            </el-menu-item>
          </el-menu>
        </nav>
      </el-aside>

      <el-container class="app-content">
        <el-header class="app-header">
          <el-button text circle class="menu-toggle" aria-label="切换侧栏" @click="ui.toggleSidebar">
            <el-icon v-if="ui.sidebarCollapsed"><Expand /></el-icon>
            <el-icon v-else><Fold /></el-icon>
          </el-button>
          <span class="header-title">{{ pageTitle }}</span>
          <div class="header-search">
            <el-input
              placeholder="搜索照片、地点、相机…"
              size="small"
              clearable
              @keyup.enter="submitSearch(($event.target as HTMLInputElement).value)"
            >
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
          </div>
          <div class="spacer" />
          <ConnectionBadge />
          <el-button v-if="auth.can('UPLOAD')" type="primary" size="small" :icon="UploadFilled" @click="openUpload">
            上传
          </el-button>
          <el-badge :value="task.running" :hidden="task.running === 0" class="task-badge">
            <el-button text circle aria-label="任务中心" @click="ui.openTaskDrawer">
              <el-icon><DataLine /></el-icon>
            </el-button>
          </el-badge>
          <el-dropdown trigger="click">
            <button type="button" class="user-chip" aria-label="账户菜单">
              <span class="avatar">{{ (auth.user?.displayName || auth.user?.username || '?').slice(0, 1).toUpperCase() }}</span>
              <span class="user-meta">
                <b>{{ auth.user?.displayName ?? auth.user?.username }}</b>
                <small>{{ auth.user?.role }}</small>
              </span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ auth.user?.username }}</el-dropdown-item>
                <el-dropdown-item divided @click="router.push('/settings/security')">账户与安全</el-dropdown-item>
                <el-dropdown-item @click="router.push('/tasks')">任务中心</el-dropdown-item>
                <el-dropdown-item divided @click="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </el-header>

        <el-main class="app-main">
          <router-view v-slot="{ Component }">
            <component :is="Component" />
          </router-view>
        </el-main>
      </el-container>
    </el-container>

    <nav class="mobile-nav" aria-label="底部导航">
      <router-link to="/" class="mobile-nav-item" :class="{ active: route.name === 'timeline' }">
        <el-icon><Picture /></el-icon><span>时间轴</span>
      </router-link>
      <router-link to="/albums" class="mobile-nav-item" :class="{ active: route.name === 'albums' }">
        <el-icon><Collection /></el-icon><span>相册</span>
      </router-link>
      <router-link to="/search" class="mobile-nav-item" :class="{ active: route.name === 'search' }">
        <el-icon><Search /></el-icon><span>搜索</span>
      </router-link>
      <router-link to="/shares" class="mobile-nav-item" :class="{ active: route.name === 'shares' }">
        <el-icon><Share /></el-icon><span>分享</span>
      </router-link>
      <router-link to="/settings/security" class="mobile-nav-item" :class="{ active: String(route.path).startsWith('/settings') }">
        <el-icon><User /></el-icon><span>我的</span>
      </router-link>
    </nav>

    <TaskDrawer />
    <UploadDrawer />
    <DesktopWatcherBridge />
    <DesktopDropHandler />
  </div>
</template>

<style scoped>
.app-shell {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.app-body {
  flex: 1;
  min-height: 0;
}
.app-aside {
  background: var(--ca-header);
  color: #e5e7eb;
  transition: width 0.2s ease;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.brand {
  height: 60px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  cursor: pointer;
  flex-shrink: 0;
}
.brand-mark {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 800;
  background: linear-gradient(135deg, #6366f1, #22d3ee);
  color: #fff;
  flex-shrink: 0;
}
.brand-name {
  font-size: 15px;
  font-weight: 700;
  color: #fff;
  letter-spacing: 0.3px;
}
.nav {
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
}
.nav-menu {
  border-right: none;
  background: transparent;
  --el-menu-bg-color: transparent;
  --el-menu-text-color: #cbd5e1;
  --el-menu-hover-bg-color: rgba(255, 255, 255, 0.08);
  --el-menu-active-color: #fff;
}
.nav-menu :deep(.el-menu-item.is-active) {
  background: rgba(99, 102, 241, 0.28);
  border-radius: 8px;
  margin: 4px 8px;
}
.nav-menu :deep(.el-sub-menu .el-menu) {
  background: transparent;
}
.app-content {
  min-width: 0;
  background: var(--ca-bg);
}
.app-header {
  height: 60px;
  display: flex;
  align-items: center;
  gap: 10px;
  background: var(--ca-surface);
  border-bottom: 1px solid var(--ca-border);
  padding: 0 18px;
  flex-shrink: 0;
}
.header-title {
  font-weight: 700;
  font-size: 15px;
  white-space: nowrap;
}
.header-search {
  width: min(320px, 28vw);
  margin-left: 12px;
}
.spacer {
  flex: 1;
}
.task-badge :deep(.el-badge__content) {
  transform: translateY(-2px);
}
.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  border: 0;
  background: transparent;
  cursor: pointer;
  padding: 4px 2px;
  border-radius: 8px;
}
.user-chip:hover,
.user-chip:focus-visible {
  background: #f3f4f6;
  outline: none;
}
.avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: linear-gradient(135deg, #6366f1, #22d3ee);
  color: #fff;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 800;
}
.user-meta {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.15;
}
.user-meta b {
  font-size: 12px;
  color: #1f2937;
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.user-meta small {
  font-size: 10px;
  color: var(--ca-muted);
}
.app-main {
  padding: 0;
  background: var(--ca-bg);
  overflow-y: auto;
  min-width: 0;
}
.mobile-nav {
  display: none;
}
@media (max-width: 960px) {
  .header-search {
    display: none;
  }
}
@media (max-width: 767px) {
  .app-aside {
    display: none;
  }
  .app-header {
    height: 54px;
    padding: 0 12px;
    padding-top: env(safe-area-inset-top);
  }
  .menu-toggle,
  .header-title {
    display: none;
  }
  .user-meta {
    display: none;
  }
  .app-main {
    padding-bottom: calc(58px + env(safe-area-inset-bottom));
  }
  .mobile-nav {
    display: grid;
    grid-template-columns: repeat(5, 1fr);
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    z-index: 30;
    background: rgba(255, 255, 255, 0.96);
    border-top: 1px solid var(--ca-border);
    padding-bottom: env(safe-area-inset-bottom);
    backdrop-filter: blur(12px);
  }
  .mobile-nav-item {
    min-height: 54px;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    font-size: 10px;
    color: #6b7280;
    text-decoration: none;
  }
  .mobile-nav-item .el-icon {
    font-size: 19px;
  }
  .mobile-nav-item.active {
    color: var(--ca-brand);
    font-weight: 700;
  }
}
</style>