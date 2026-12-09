import { describe, expect, it } from 'vitest'
import { dispararCenario, type LinhaCenario, type ResultadoEnvio } from './cenario'

const LINHAS: LinhaCenario[] = [
  { id: 1, evento: 'PRODUTOS', body: '{}' },
  { id: 2, evento: 'ESTOQUE', body: '{}' },
  { id: 3, evento: 'VENDAS', body: '{}' },
]

function coletor(): {
  resultados: Map<number, ResultadoEnvio>
  aoResultado: (id: number, resultado: ResultadoEnvio) => void
} {
  const resultados = new Map<number, ResultadoEnvio>()
  return { resultados, aoResultado: (id, resultado) => resultados.set(id, resultado) }
}

describe('dispararCenario', () => {
  it('simultâneo inicia todas as linhas antes de qualquer uma terminar', async () => {
    const trilha: string[] = []
    await dispararCenario(
      LINHAS,
      async (linha) => {
        trilha.push(`inicio ${linha.id}`)
        await new Promise((resolve) => setTimeout(resolve, 1))
        trilha.push(`fim ${linha.id}`)
      },
      'simultaneo',
      () => {},
    )
    expect(trilha.slice(0, 3)).toEqual(['inicio 1', 'inicio 2', 'inicio 3'])
    expect(trilha).toHaveLength(6)
  })

  it('sequencial espera o fim de cada linha antes da próxima', async () => {
    const trilha: string[] = []
    await dispararCenario(
      LINHAS,
      async (linha) => {
        trilha.push(`inicio ${linha.id}`)
        await new Promise((resolve) => setTimeout(resolve, 1))
        trilha.push(`fim ${linha.id}`)
      },
      'sequencial',
      () => {},
    )
    expect(trilha).toEqual([
      'inicio 1',
      'fim 1',
      'inicio 2',
      'fim 2',
      'inicio 3',
      'fim 3',
    ])
  })

  it('erro em uma linha vira resultado de erro e não impede as outras', async () => {
    const { resultados, aoResultado } = coletor()
    await dispararCenario(
      LINHAS,
      async (linha) => {
        if (linha.id === 2) throw new Error('falhou')
      },
      'simultaneo',
      aoResultado,
    )
    expect(resultados.get(1)?.ok).toBe(true)
    expect(resultados.get(2)?.ok).toBe(false)
    expect(resultados.get(3)?.ok).toBe(true)
  })
})
