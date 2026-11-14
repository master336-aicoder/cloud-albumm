import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 开发服务器把 API 代理到后端时移除 Origin，避免本地用 127.0.0.1 / 局域网 IP 访问时
// 被后端 CORS 白名单（默认仅 http://localhost:5173）拒绝。生产同源部署不经过代理。
const dropOrigin = (proxy: { on: (event: string, handler: (request: { removeHeader: (name: string) => void }) => void) => void }) => {
  proxy.on('proxyReq', (request) => request.removeHeader('origin'))
}

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true, configure: dropOrigin },
      '/actuator': { target: 'http://localhost:8080', changeOrigin: true, configure: dropOrigin }
    }
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    chunkSizeWarningLimit: 1200
  }
})