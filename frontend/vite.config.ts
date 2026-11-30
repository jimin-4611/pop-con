import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

const spring = process.env.POPCON_SPRING_URL || 'http://127.0.0.1:8080';

export default defineConfig({
  base: '/popspot/',
  plugins: [react(), tailwindcss()],
  server: {
    host: '127.0.0.1',
    strictPort: true,
    proxy: {
      '^/(api|uploads|verify-email|study/waiting-room|login|logout|oauth2|default-ui\\.css)(/|\\?|$)': {
        target: spring,
        autoRewrite: true,
      },
    },
  },
});
