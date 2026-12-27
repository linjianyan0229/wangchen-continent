import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    headers: {
      'Content-Security-Policy': 'frame-ancestors https://auth.sulmate.cn',
      'Referrer-Policy': 'no-referrer',
    },
    proxy: {
      '/api': { target: 'http://127.0.0.1:18080', changeOrigin: true },
      '/ws': { target: 'ws://127.0.0.1:18080', ws: true },
    },
  },
})
