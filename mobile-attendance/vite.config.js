import { defineConfig } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'
// https://vitejs.dev/config/
export default defineConfig({
  plugins: [
    uni(),
  ],
  server: {
    // H5 调试用：/attendance 代理到本地若依后端（ruoyi-admin 默认 8080）
    proxy: {
      '/attendance': 'http://localhost:8080',
    },
  },
})
