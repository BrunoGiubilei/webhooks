import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Em desenvolvimento o Vite roda na 5173 e a API na 8080.
// O proxy faz o navegador falar sempre com a mesma origem (/api/...),
// igual ao deploy final, quando a SPA e servida pelo proprio Spring Boot.
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/webhooks': 'http://localhost:8080',
    },
  },
})
