import { apiTexto } from './cliente'

/** O que o painel precisa de um scrape, já separado por série. */
export interface SnapshotMetricas {
  /** Momento da coleta (ms): base para derivar taxa do counter. */
  t: number
  /** webhook_eventos_total por resultado (sucesso/reentrega/duplicado/falha). */
  eventos: Record<string, number>
  /** webhook_lag_broker_mensagens por partição. */
  lag: Record<string, number>
  /** webhook_status por status do banco (1–5). */
  status: Record<string, number>
}

/**
 * Lê linhas do formato Prometheus:
 *   webhook_eventos_total{resultado="sucesso",} 12.0
 * Filtra pelo nome exato (o startsWith evita pegar _created e afins).
 */
export function extrairSeries(
  texto: string,
  nome: string,
  rotulo: string,
): Record<string, number> {
  const series: Record<string, number> = {}
  const prefixo = `${nome}{`
  for (const linha of texto.split('\n')) {
    if (!linha.startsWith(prefixo)) continue
    const fimTags = linha.indexOf('}')
    if (fimTags < 0) continue
    const valor = Number(linha.slice(fimTags + 1).trim())
    const tag = linha.slice(prefixo.length, fimTags).match(new RegExp(`${rotulo}="([^"]*)"`))
    if (tag && Number.isFinite(valor)) series[tag[1]] = valor
  }
  return series
}

export async function consultarMetricas(): Promise<SnapshotMetricas> {
  const texto = await apiTexto('/api/metricas/prometheus')
  return {
    t: Date.now(),
    eventos: extrairSeries(texto, 'webhook_eventos_total', 'resultado'),
    lag: extrairSeries(texto, 'webhook_lag_broker', 'partition'),
    status: extrairSeries(texto, 'webhook_status', 'status'),
  }
}

/** Taxa por segundo entre dois snapshots: (agora - antes) / segundos. Counter só cresce. */
export function derivarTaxa(
  anterior: SnapshotMetricas,
  atual: SnapshotMetricas,
): Record<string, number> {
  const segundos = (atual.t - anterior.t) / 1000
  if (segundos <= 0) return {}
  const taxa: Record<string, number> = {}
  for (const [resultado, valor] of Object.entries(atual.eventos)) {
    const antes = anterior.eventos[resultado] ?? 0
    taxa[resultado] = Math.max(0, valor - antes) / segundos
  }
  return taxa
}
