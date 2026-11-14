import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import { isDesktop } from './desktop/bridge'
import { useConnectionStore } from './stores/connection'
import './styles/main.css'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)
app.use(ElementPlus, { locale: zhCn })

if (isDesktop) {
  const connection = useConnectionStore(pinia)
  connection.bindRuntimeEvents()
  connection.startPolling(30000)
  void connection.check()
}

window.addEventListener('ca:unauthorized', () => {
  const current = router.currentRoute.value
  if (current.meta.public) return
  void router.replace(
    isDesktop
      ? { name: 'connect', query: { redirect: current.fullPath } }
      : { name: 'login', query: { redirect: current.fullPath } }
  )
})

app.mount('#app')