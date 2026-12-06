import { defineConfig } from 'vite';

export default defineConfig({
  base: './', // Electron / Android 앱에서 상대 경로로 로드
  build: { target: 'es2022', chunkSizeWarningLimit: 1500 },
  server: { host: true },
});
