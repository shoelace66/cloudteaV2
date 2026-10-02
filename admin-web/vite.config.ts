import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig({
  base: './',
  plugins: [vue()],
  server: { port: 5174, strictPort: true, proxy: { '/api': { target: 'http://localhost:8082', changeOrigin: true } } }
})
