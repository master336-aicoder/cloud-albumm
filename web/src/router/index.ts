import { createRouter, createWebHistory, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/modules/auth'
import { isDesktop } from '@/desktop/bridge'

declare module 'vue-router' {
  interface RouteMeta {
    public?: boolean
    title?: string
    perms?: string[]
    ownerOnly?: boolean
  }
}

const router = createRouter({
  history: isDesktop ? createWebHashHistory() : createWebHistory(),
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.path === from.path) return false
    return { top: 0 }
  },
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/login/LoginView.vue'),
      meta: { public: true, title: '登录' }
    },
    {
      path: '/connect',
      name: 'connect',
      component: () => import('@/views/desktop/ConnectView.vue'),
      meta: { public: true, title: '连接实例' }
    },
    {
      path: '/setup',
      name: 'setup',
      component: () => import('@/views/setup/SetupView.vue'),
      meta: { public: true, title: '首启向导' }
    },
    {
      path: '/s/:token',
      component: () => import('@/layouts/ShareLayout.vue'),
      meta: { public: true },
      children: [
        {
          path: '',
          name: 'share-gallery',
          component: () => import('@/views/share/ShareGalleryView.vue'),
          meta: { public: true, title: '分享相册' }
        }
      ]
    },
    {
      path: '/',
      component: () => import('@/layouts/DefaultLayout.vue'),
      children: [
        {
          path: '',
          name: 'timeline',
          component: () => import('@/views/timeline/TimelineView.vue'),
          meta: { title: '时间轴' }
        },
        {
          path: 'libraries/:id/explorer',
          name: 'explorer',
          component: () => import('@/views/explorer/ExplorerView.vue'),
          meta: { title: '目录浏览' }
        },
        {
          path: 'assets/:id',
          name: 'viewer',
          component: () => import('@/views/viewer/ViewerView.vue'),
          meta: { title: '查看器' }
        },
        {
          path: 'albums',
          name: 'albums',
          component: () => import('@/views/albums/AlbumsView.vue'),
          meta: { title: '相册' }
        },
        {
          path: 'albums/:id',
          name: 'album-detail',
          component: () => import('@/views/albums/AlbumDetailView.vue'),
          meta: { title: '相册详情' }
        },
        {
          path: 'people',
          name: 'people',
          component: () => import('@/views/people/PeopleView.vue'),
          meta: { title: '人物' }
        },
        {
          path: 'people/:id',
          name: 'person-detail',
          component: () => import('@/views/people/PersonDetailView.vue'),
          meta: { title: '人物详情' }
        },
        {
          path: 'map',
          name: 'map',
          component: () => import('@/views/map/MapView.vue'),
          meta: { title: '地图' }
        },
        {
          path: 'search',
          name: 'search',
          component: () => import('@/views/search/SearchView.vue'),
          meta: { title: '搜索' }
        },
        {
          path: 'shares',
          name: 'shares',
          component: () => import('@/views/shares/SharesView.vue'),
          meta: { title: '分享管理', perms: ['CREATE_SHARE'] }
        },
        {
          path: 'duplicates',
          name: 'duplicates',
          component: () => import('@/views/duplicates/DuplicatesView.vue'),
          meta: { title: '重复照片' }
        },
        {
          path: 'trash',
          name: 'trash',
          component: () => import('@/views/library/TrashView.vue'),
          meta: { title: '回收站' }
        },
        {
          path: 'tasks',
          name: 'task-center',
          component: () => import('@/views/system/TaskCenterView.vue'),
          meta: { title: '任务中心' }
        },
        {
          path: 'settings/storage',
          name: 'storage-settings',
          component: () => import('@/views/settings/StorageSettingsView.vue'),
          meta: { title: '存储设置', perms: ['MANAGE_STORAGE', 'MANAGE_SYSTEM'] }
        },
        {
          path: 'settings/libraries',
          name: 'library-settings',
          component: () => import('@/views/settings/LibrarySettingsView.vue'),
          meta: { title: '媒体库设置', perms: ['MANAGE_ALBUM', 'MANAGE_STORAGE', 'MANAGE_SYSTEM'] }
        },
        {
          path: 'settings/users',
          name: 'user-settings',
          component: () => import('@/views/settings/UsersView.vue'),
          meta: { title: '用户与权限', perms: ['MANAGE_USER'] }
        },
        {
          path: 'settings/devices',
          name: 'device-settings',
          component: () => import('@/views/settings/DevicePairingView.vue'),
          meta: { title: '设备配对', perms: ['MANAGE_USER', 'MANAGE_SYSTEM'] }
        },
        {
          path: 'settings/security',
          name: 'security-settings',
          component: () => import('@/views/settings/SecurityView.vue'),
          meta: { title: '账户与安全' }
        },
        {
          path: 'settings/desktop',
          name: 'desktop-settings',
          component: () => import('@/views/settings/DesktopSettingsView.vue'),
          meta: { title: '桌面设置' }
        },
        {
          path: 'settings/system',
          name: 'system-settings',
          component: () => import('@/views/settings/SystemSettingsView.vue'),
          meta: { title: '系统设置', perms: ['MANAGE_SYSTEM'] }
        }
      ]
    },
    {
      path: '/403',
      name: 'forbidden',
      component: () => import('@/views/ForbiddenView.vue'),
      meta: { public: true, title: '无权访问' }
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/views/NotFoundView.vue'),
      meta: { public: true, title: '页面不存在' }
    }
  ]
})

router.beforeEach(async (to) => {
  document.title = to.meta.title ? `${to.meta.title} · CloudAlbum` : 'CloudAlbum'
  const auth = useAuthStore()

  if (to.meta.public) {
    if (to.name === 'login' && auth.user) {
      return { name: 'timeline' }
    }
    if (to.name === 'login' && isDesktop) {
      return { name: 'connect' }
    }
    if (to.name === 'setup') {
      try {
        const status = await authApi.setupStatus()
        if (status.initialized) return { name: 'login' }
      } catch {
        // 状态不可用时交给页面处理
      }
    }
    return true
  }

  if (!auth.user) {
    const ok = await auth.bootstrap()
    if (!ok) {
      return isDesktop
        ? { name: 'connect', query: { redirect: to.fullPath } }
        : { name: 'login', query: { redirect: to.fullPath } }
    }
  }

  if (to.meta.ownerOnly && !auth.isOwner) {
    return { name: 'forbidden' }
  }
  const required = to.meta.perms
  if (required?.length && !auth.canAny(...required)) {
    return { name: 'forbidden' }
  }
  return true
})

export default router