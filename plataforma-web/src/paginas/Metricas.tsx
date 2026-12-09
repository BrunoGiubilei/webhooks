import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import {
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { mensagemDeErro } from '../api/cliente'
import { listarDlt } from '../api/dlt'
import { consultarMetricas, derivarTaxa, type SnapshotMetricas } from '../api/metricas'

const RESULTADOS = ['sucesso', 'reentrega', 'duplicado', 'falha'] as const
const CORES_RESULTADO: Record<string, string> = {
  sucesso: '#10b981',
  reentrega: '#3b82f6',
  duplicado: '#94a3b8',
  falha: '#ef4444',
}
const CORES_PARTICAO = ['#6366f1', '#f59e0b', '#14b8a6', '#ec4899', '#84cc16']
const CORES_STATUS: Record<string, string> = {
  '1': '#f59e0b',
  '2': '#3b82f6',
  '3': '#10b981',
  '4': '#ef4444',
  '5': '#94a3b8',
}
const VALORES_POR_MINUTO = 25 // 1 ponto a cada 5 s: ~2 min de histórico

const formatadorHora = new Intl.DateTimeFormat('pt-BR', { timeStyle: 'medium' })

function card(titulo: string, children: React.ReactNode) {
  return (
    <div className="rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <h3 className="mb-2 text-sm font-medium text-slate-500">{titulo}</h3>
      {children}
    </div>
  )
}

export function Metricas() {
  const metricas = useQuery({
    queryKey: ['metricas'],
    queryFn: consultarMetricas,
    refetchInterval: 5000,
  })
  const dlt = useQuery({
    queryKey: ['dlt', 'contagem'],
    queryFn: () => listarDlt(500),
    refetchInterval: 5000,
  })

  // Histórico em memória (o Prometheus guarda; aqui é só a janela do painel).
  const [historico, setHistorico] = useState<SnapshotMetricas[]>([])
  useEffect(() => {
    const ponto = metricas.data
    if (!ponto) return
    setHistorico((atual) => {
      if (atual.length > 0 && atual[atual.length - 1].t === ponto.t) return atual
      return [...atual, ponto].slice(-VALORES_POR_MINUTO)
    })
  }, [metricas.data])

  const ultimo = historico[historico.length - 1]
  const taxas: Array<Record<string, number> & { t: number }> = historico
    .slice(1)
    .map((ponto, i) => ({
      t: ponto.t,
      ...derivarTaxa(historico[i], ponto),
    }))
  const dadosTaxa = taxas.map((taxa) => ({
    hora: formatadorHora.format(taxa.t),
    ...Object.fromEntries(RESULTADOS.map((r) => [r, Number((taxa[r] ?? 0).toFixed(2))])),
  }))
  const particoes = Object.keys(ultimo?.lag ?? {}).sort()
  const dadosLag = historico.map((ponto) => ({
    hora: formatadorHora.format(ponto.t),
    ...Object.fromEntries(particoes.map((p) => [`p${p}`, ponto.lag[p] ?? 0])),
  }))
  const statusVistos = Object.keys(ultimo?.status ?? {}).sort()
  const dadosStatus = historico.map((ponto) => ({
    hora: formatadorHora.format(ponto.t),
    ...Object.fromEntries(statusVistos.map((s) => [`s${s}`, ponto.status[s] ?? 0])),
  }))

  const lagTotal = Object.values(ultimo?.lag ?? {}).reduce((soma, v) => soma + v, 0)

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Métricas</h2>
        <p className="mt-1 text-sm text-slate-500">
          Scrape de <code>/api/metricas/prometheus</code> (proxy autenticado do registro Micrometer),
          coletado a cada 5 s. A taxa é derivada do counter acumulado.
        </p>
      </div>

      {metricas.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(metricas.error)}
        </p>
      )}

      <div className="grid gap-3 sm:grid-cols-3 lg:grid-cols-6">
        {RESULTADOS.map((resultado) => (
          <div
            key={resultado}
            className="rounded-lg border border-slate-200 bg-white p-3 dark:border-slate-800 dark:bg-slate-900"
          >
            <p className="text-xs text-slate-500">{resultado}</p>
            <p className="text-xl font-semibold tabular-nums">{ultimo?.eventos[resultado] ?? 0}</p>
          </div>
        ))}
        <div className="rounded-lg border border-slate-200 bg-white p-3 dark:border-slate-800 dark:bg-slate-900">
          <p className="text-xs text-slate-500">lag total</p>
          <p className="text-xl font-semibold tabular-nums">{lagTotal}</p>
        </div>
        <div className="rounded-lg border border-slate-200 bg-white p-3 dark:border-slate-800 dark:bg-slate-900">
          <p className="text-xs text-slate-500">na DLT</p>
          <p className="text-xl font-semibold tabular-nums">{dlt.data?.length ?? 0}</p>
        </div>
      </div>

      {card(
        'taxa de eventos por segundo (counter webhook.eventos)',
        <ResponsiveContainer width="100%" height={260}>
          <LineChart data={dadosTaxa}>
            <CartesianGrid strokeDasharray="3 3" stroke="#64748b33" />
            <XAxis dataKey="hora" tick={{ fontSize: 11 }} />
            <YAxis tick={{ fontSize: 11 }} allowDecimals />
            <Tooltip />
            <Legend />
            {RESULTADOS.map((resultado) => (
              <Line
                key={resultado}
                type="monotone"
                dataKey={resultado}
                stroke={CORES_RESULTADO[resultado]}
                dot={false}
                isAnimationActive={false}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>,
      )}

      {card(
        'lag do broker por partição (webhook.lag.broker.mensagens)',
        <ResponsiveContainer width="100%" height={220}>
          <LineChart data={dadosLag}>
            <CartesianGrid strokeDasharray="3 3" stroke="#64748b33" />
            <XAxis dataKey="hora" tick={{ fontSize: 11 }} />
            <YAxis tick={{ fontSize: 11 }} allowDecimals={false} />
            <Tooltip />
            <Legend />
            {particoes.map((particao, i) => (
              <Line
                key={particao}
                type="monotone"
                dataKey={`p${particao}`}
                name={`partição ${particao}`}
                stroke={CORES_PARTICAO[i % CORES_PARTICAO.length]}
                dot={false}
                isAnimationActive={false}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>,
      )}

      {card(
        'linhas por status no banco (webhook.status)',
        <ResponsiveContainer width="100%" height={220}>
          <LineChart data={dadosStatus}>
            <CartesianGrid strokeDasharray="3 3" stroke="#64748b33" />
            <XAxis dataKey="hora" tick={{ fontSize: 11 }} />
            <YAxis tick={{ fontSize: 11 }} allowDecimals={false} />
            <Tooltip />
            <Legend />
            {statusVistos.map((status) => (
              <Line
                key={status}
                type="monotone"
                dataKey={`s${status}`}
                name={`status ${status}`}
                stroke={CORES_STATUS[status] ?? '#94a3b8'}
                dot={false}
                isAnimationActive={false}
              />
            ))}
          </LineChart>
        </ResponsiveContainer>,
      )}

      {historico.length < 2 && (
        <p className="text-sm text-slate-500">
          Coletando… o gráfico de taxa precisa de pelo menos duas coletas (5 s cada).
        </p>
      )}
    </section>
  )
}
