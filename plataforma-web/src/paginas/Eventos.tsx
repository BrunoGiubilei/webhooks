import { useQuery } from '@tanstack/react-query'
import { mensagemDeErro } from '../api/cliente'
import { consultarSimulacao } from '../api/simulacao'

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'medium' })

export function Eventos() {
  const simulacao = useQuery({
    queryKey: ['simulacao'],
    queryFn: consultarSimulacao,
    // Mesmo papel do @st.fragment(run_every=2) do Streamlit: repete a consulta.
    refetchInterval: 2000,
  })

  const estado = simulacao.data

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Gerar eventos</h2>
        <p className="mt-1 text-sm text-slate-500">
          Estado da simulação de carga agora. Enviar webhook e iniciar/parar a simulação chegam na
          fase 3.
        </p>
      </div>

      {simulacao.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(simulacao.error)}
        </p>
      )}

      <div className="rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
        <div className="flex flex-wrap items-center gap-3">
          <span
            className={`inline-block rounded-full px-2.5 py-0.5 text-xs font-medium ${
              estado?.rodando
                ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200'
                : 'bg-slate-200 text-slate-700 dark:bg-slate-800 dark:text-slate-300'
            }`}
          >
            {estado?.rodando ? 'rodando' : 'parada'}
          </span>
          <span className="text-xs text-slate-500">
            atualiza a cada 2 s{estado?.inicio ? ` · desde ${formatadorData.format(new Date(estado.inicio))}` : ''}
          </span>
        </div>

        <dl className="mt-4 grid grid-cols-3 gap-3 sm:max-w-md">
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">enviados</dt>
            <dd className="text-xl font-semibold tabular-nums">{estado?.enviados ?? 0}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">aceitos</dt>
            <dd className="text-xl font-semibold tabular-nums">{estado?.aceitos ?? 0}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">erros</dt>
            <dd className="text-xl font-semibold tabular-nums">{estado?.erros ?? 0}</dd>
          </div>
        </dl>

        {estado?.parametros && (
          <p className="mt-3 text-xs text-slate-500">
            taxa {estado.parametros.taxa}/s · duração {estado.parametros.duracaoSegundos}s · empresas{' '}
            {estado.parametros.empresas} · falha {estado.parametros.percentualFalha}% · duplicado{' '}
            {estado.parametros.percentualDuplicado}%
            {estado.parametros.semFalhas ? ' · sem falhas' : ''}
          </p>
        )}
      </div>
    </section>
  )
}
