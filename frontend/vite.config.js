import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// The React dev server forwards /api calls to the Spring Boot backend on port 8080.
export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy: { '/api': 'http://localhost:8080' } },
})
