import { useQuery } from '@tanstack/react-query'
import { mensagemDeErro } from '../api/cliente'
import { listarIntegracoes } from '../api/integracoes'

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' })

export function Integracoes() {
  const integracoes = useQuery({ queryKey: ['integracoes'], queryFn: listarIntegracoes })

  const classeBotao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 dark:border-slate-700 dark:hover:bg-slate-800'

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Integrações</h2>
        <p className="mt-1 text-sm text-slate-500">
          Credenciais empresa/ERP com segredo HMAC. O segredo é mascarado pela API; criação e
          rotação chegam na fase 3. Só ADMIN.
        </p>
      </div>

      <div className="flex items-center gap-3">
        <button type="button" onClick={() => integracoes.refetch()} className={classeBotao}>
          Atualizar
        </button>
        {integracoes.data && <span className="text-sm text-slate-500">{integracoes.data.length} integração(ões)</span>}
      </div>

      {integracoes.isLoading && <p className="text-sm text-slate-500">Carregando…</p>}
      {integracoes.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(integracoes.error)}
        </p>
      )}
      {integracoes.data?.length === 0 && <p className="text-sm text-slate-500">Nenhuma integração cadastrada.</p>}

      {integracoes.data && integracoes.data.length > 0 && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
              <tr>
                <th className="px-3 py-2">#</th>
                <th className="px-3 py-2">Empresa</th>
                <th className="px-3 py-2">ERP</th>
                <th className="px-3 py-2">Ativo</th>
                <th className="px-3 py-2">Segredo</th>
                <th className="px-3 py-2">Criado em</th>
                <th className="px-3 py-2">Atualizado em</th>
              </tr>
            </thead>
            <tbody>
              {integracoes.data.map((integracao) => (
                <tr key={integracao.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                  <td className="px-3 py-2 font-mono text-xs">{integracao.id}</td>
                  <td className="px-3 py-2">{integracao.empresa}</td>
                  <td className="px-3 py-2">{integracao.erp}</td>
                  <td className="px-3 py-2">
                    <span
                      className={`inline-block rounded-full px-2 py-0.5 text-xs font-medium ${
                        integracao.ativo
                          ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200'
                          : 'bg-slate-200 text-slate-700 dark:bg-slate-800 dark:text-slate-300'
                      }`}
                    >
                      {integracao.ativo ? 'ativo' : 'inativo'}
                    </span>
                  </td>
                  <td className="px-3 py-2 font-mono text-xs">{integracao.segredoMascarado}</td>
                  <td className="px-3 py-2 text-xs text-slate-500">
                    {formatadorData.format(new Date(integracao.criadoEm))}
                  </td>
                  <td className="px-3 py-2 text-xs text-slate-500">
                    {formatadorData.format(new Date(integracao.atualizadoEm))}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
