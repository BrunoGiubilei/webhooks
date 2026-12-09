import { describe, expect, it } from 'vitest'
import { derivarTaxa, extrairSeries, type SnapshotMetricas } from './metricas'

const SCRAPE = `# HELP webhook_eventos_total Eventos de webhook por resultado do processamento
# TYPE webhook_eventos_total counter
webhook_eventos_total{resultado="sucesso"} 10.0
webhook_eventos_total{resultado="falha"} 2.0
webhook_eventos_total_created{resultado="sucesso"} 1700000000.0
webhook_lag_broker{partition="0"} 3.0
webhook_lag_broker{partition="1"} 0.0
webhook_lag_broker_mensagens 3.0
webhook_status{status="3"} 9.0
`

function snapshot(t: number, eventos: Record<string, number>): SnapshotMetricas {
  return { t, eventos, lag: {}, status: {} }
}

describe('extrairSeries', () => {
  it('lê só as linhas do nome exato, com as tags', () => {
    expect(extrairSeries(SCRAPE, 'webhook_eventos_total', 'resultado')).toEqual({
      sucesso: 10,
      falha: 2,
    })
  })

  it('não confunde o gauge total (sem tags) com o por partição', () => {
    expect(extrairSeries(SCRAPE, 'webhook_lag_broker', 'partition')).toEqual({ '0': 3, '1': 0 })
  })

  it('devolve vazio para métrica que não existe', () => {
    expect(extrairSeries(SCRAPE, 'webhook_inexistente', 'status')).toEqual({})
  })
})

describe('derivarTaxa', () => {
  it('divide a diferença do counter pelo intervalo em segundos', () => {
    const taxa = derivarTaxa(
      snapshot(1000, { sucesso: 10, falha: 1 }),
      snapshot(6000, { sucesso: 20, falha: 3 }),
    )
    expect(taxa.sucesso).toBe(2)
    expect(taxa.falha).toBe(0.4)
  })

  it('não deixa a taxa negativa (reinício do processo zera o counter)', () => {
    const taxa = derivarTaxa(snapshot(1000, { sucesso: 50 }), snapshot(6000, { sucesso: 5 }))
    expect(taxa.sucesso).toBe(0)
  })

  it('devolve vazio quando o intervalo é zero', () => {
    expect(derivarTaxa(snapshot(1000, { sucesso: 1 }), snapshot(1000, { sucesso: 2 }))).toEqual({})
  })
})
