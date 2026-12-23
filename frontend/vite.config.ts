import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://127.0.0.1:1122',
      '/dav': 'http://127.0.0.1:1122',
      '/fonts': 'http://127.0.0.1:1122',
      '/get': 'http://127.0.0.1:1122',
      '/save': 'http://127.0.0.1:1122',
      '/delete': 'http://127.0.0.1:1122',
      '/refresh': 'http://127.0.0.1:1122',
      '/addLocalBook': 'http://127.0.0.1:1122',
      '/testReplaceRule': 'http://127.0.0.1:1122',
      '/cover': 'http://127.0.0.1:1122',
      '/image': 'http://127.0.0.1:1122',
      '/searchBook': { target: 'ws://127.0.0.1:1122', ws: true },
      '/bookSourceDebug': { target: 'ws://127.0.0.1:1122', ws: true },
      '/rssSourceDebug': { target: 'ws://127.0.0.1:1122', ws: true },
    },
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    assetsInlineLimit: 4096,
    rollupOptions: {
      output: {
        manualChunks: {
          vendor: ['vue', 'vue-router', 'pinia', 'axios', 'lucide-vue-next'],
        },
      },
    },
  },
})
