import { NavLink, Outlet } from 'react-router'
import { useAutenticacao } from '../auth/contexto'
import { useTema } from '../tema'

interface ItemMenu {
  para: string
  rotulo: string
  icone: string
  somenteAdmin?: boolean
}

const itensMenu: ItemMenu[] = [
  { para: '/', rotulo: 'Início', icone: '🏠' },
  { para: '/eventos', rotulo: 'Gerar eventos', icone: '📤' },
  { para: '/recebidos', rotulo: 'Eventos recebidos', icone: '🗄️' },
  { para: '/dlt', rotulo: 'DLT', icone: '♻️' },
  { para: '/estoque', rotulo: 'Estoque', icone: '📦' },
  { para: '/metricas', rotulo: 'Métricas', icone: '📈' },
  { para: '/cadastros', rotulo: 'Cadastros', icone: '🗂️' },
  { para: '/produtos', rotulo: 'Produtos', icone: '🏷️' },
  { para: '/clientes-finais', rotulo: 'Clientes finais', icone: '🧾' },
  { para: '/integracoes', rotulo: 'Integrações', icone: '🔑', somenteAdmin: true },
  { para: '/usuarios', rotulo: 'Usuários', icone: '👥', somenteAdmin: true },
]

export function Layout() {
  const { sessao, sair } = useAutenticacao()
  const { tema, alternar } = useTema()
  const ehAdmin = sessao?.perfis.includes('ADMIN') ?? false
  const itensVisiveis = itensMenu.filter((item) => !item.somenteAdmin || ehAdmin)

  return (
    <div className="flex h-full bg-slate-50 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      <aside className="flex w-60 shrink-0 flex-col border-r border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        <div className="border-b border-slate-200 px-4 py-5 dark:border-slate-800">
          <h1 className="text-lg font-semibold">Plataforma</h1>
          <p className="text-xs text-slate-500">integração · webhooks</p>
        </div>

        <nav className="flex-1 space-y-1 overflow-y-auto p-2">
          {itensVisiveis.map((item) => (
            <NavLink
              key={item.para}
              to={item.para}
              end={item.para === '/'}
              className={({ isActive }) =>
                `flex items-center gap-3 rounded-md px-3 py-2 text-sm transition ${
                  isActive
                    ? 'bg-indigo-600 text-white'
                    : 'text-slate-700 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-slate-800'
                }`
              }
            >
              <span aria-hidden>{item.icone}</span>
              {item.rotulo}
            </NavLink>
          ))}
        </nav>

        <div className="border-t border-slate-200 p-3 text-sm dark:border-slate-800">
          <p className="font-medium">{sessao?.usuario}</p>
          <p className="text-xs text-slate-500">{sessao?.perfis.join(' · ')}</p>
          <button
            type="button"
            onClick={sair}
            className="mt-2 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 dark:border-slate-700 dark:hover:bg-slate-800"
          >
            Sair
          </button>
        </div>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex items-center justify-between border-b border-slate-200 bg-white px-6 py-3 dark:border-slate-800 dark:bg-slate-900">
          <span className="text-sm text-slate-500">console da API Spring Boot</span>
          <button
            type="button"
            onClick={alternar}
            className="rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 dark:border-slate-700 dark:hover:bg-slate-800"
          >
            {tema === 'escuro' ? '☀️ Tema claro' : '🌙 Tema escuro'}
          </button>
        </header>
        <main className="min-w-0 flex-1 overflow-auto p-6">
          <Outlet />
        </main>
      </div>
    </div>
  )
}
