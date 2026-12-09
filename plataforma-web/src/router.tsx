import { createBrowserRouter, Navigate } from 'react-router'
import { useAutenticacao } from './auth/contexto'
import { Layout } from './componentes/Layout'
import { Cadastros } from './paginas/Cadastros'
import { ClientesFinais } from './paginas/ClientesFinais'
import { Dlt } from './paginas/Dlt'
import { Estoque } from './paginas/Estoque'
import { Eventos } from './paginas/Eventos'
import { Inicio } from './paginas/Inicio'
import { Integracoes } from './paginas/Integracoes'
import { Login } from './paginas/Login'
import { Metricas } from './paginas/Metricas'
import { Produtos } from './paginas/Produtos'
import { Recebidos } from './paginas/Recebidos'
import { Usuarios } from './paginas/Usuarios'

/** Sem sessão válida, manda para o login; com sessão, renderiza o layout com a página filha. */
function RotaProtegida() {
  const { sessao, carregando } = useAutenticacao()
  if (carregando) return <div className="p-8 text-sm text-slate-500">Carregando…</div>
  if (!sessao) return <Navigate to="/login" replace />
  return <Layout />
}

export const roteador = createBrowserRouter([
  { path: '/login', element: <Login /> },
  {
    path: '/',
    element: <RotaProtegida />,
    children: [
      { index: true, element: <Inicio /> },
      { path: 'eventos', element: <Eventos /> },
      { path: 'recebidos', element: <Recebidos /> },
      { path: 'dlt', element: <Dlt /> },
      { path: 'estoque', element: <Estoque /> },
      { path: 'metricas', element: <Metricas /> },
      { path: 'cadastros', element: <Cadastros /> },
      { path: 'produtos', element: <Produtos /> },
      { path: 'clientes-finais', element: <ClientesFinais /> },
      { path: 'integracoes', element: <Integracoes /> },
      { path: 'usuarios', element: <Usuarios /> },
    ],
  },
  { path: '*', element: <Navigate to="/" replace /> },
])
