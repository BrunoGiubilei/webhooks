import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { RouterProvider } from 'react-router/dom'
import './index.css'
import { ProvedorAutenticacao } from './auth/contexto.tsx'
import { roteador } from './router.tsx'
import { aplicarTemaInicial } from './tema.ts'

aplicarTemaInicial()

// Um cliente de cache por aplicação: as queries compartilham cache, refetch e estados.
const clienteDeConsultas = new QueryClient()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={clienteDeConsultas}>
      <ProvedorAutenticacao>
        <RouterProvider router={roteador} />
      </ProvedorAutenticacao>
    </QueryClientProvider>
  </StrictMode>,
)
