import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: { port: 5173, proxy: { '/api': { target: process.env.API_TARGET || 'http://localhost:8080', changeOrigin: true } } },
  test: { environment: 'happy-dom', include: ['src/**/*.test.ts'], restoreMocks: true },
  build: { chunkSizeWarningLimit: 1100, rolldownOptions: { output: { codeSplitting: { groups: [
    { name: 'charts', test: /node_modules[\\/]echarts|node_modules[\\/]zrender/ },
    { name: 'element-plus', test: /node_modules[\\/]element-plus/ }
  ] } } } }
})
