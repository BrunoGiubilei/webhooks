import { describe, expect, it } from 'vitest'
import {
  analisarJson,
  cenarioFluxoCompleto,
  cenarioRajada,
  gerarExemplo,
  gerarFalha,
  preRequisito,
} from './exemplos'

const CONHECIDOS = ['ESTOQUE', 'PRODUTOS', 'NOTA_FISCAL', 'VENDAS']

function corpo(evento: string): Record<string, unknown> {
  return JSON.parse(gerarExemplo(evento)) as Record<string, unknown>
}

describe('exemplos de body', () => {
  it.each(CONHECIDOS)('%s gera JSON válido', (evento) => {
    expect(() => JSON.parse(gerarExemplo(evento))).not.toThrow()
  })

  it('estoque traz os campos que o handler exige', () => {
    const body = corpo('ESTOQUE')
    expect(body.sku).toBe('QM-500')
    expect(body.deposito).toBe('01')
    expect(body.tipo).toBe('ENTRADA')
    expect(body.quantidade).toBe(12)
  })

  it('produtos traz o cadastro completo do SKU', () => {
    const body = corpo('PRODUTOS')
    expect(body.sku).toBe('QM-500')
    expect(body.nome).toBeTruthy()
    expect(body.codbarras).toBeTruthy()
  })

  it('nota fiscal traz itens repetidos do mesmo SKU (o handler agrupa)', () => {
    const body = corpo('NOTA_FISCAL')
    const itens = body.itens as Array<{ sku: string; quantidade: number }>
    expect(itens).toHaveLength(2)
    expect(itens.every((item) => item.sku === 'QM-500')).toBe(true)
  })

  it('vendas passa no contrato da borda (numero, deposito, itens e CPF válido)', () => {
    const body = corpo('VENDAS')
    expect(body.numero).toMatch(/^P-/)
    expect(body.deposito).toBe('01')
    expect((body.itens as unknown[]).length).toBeGreaterThan(0)
    expect(body.clienteDocumento).toBe('529.982.247-25')
  })

  it('dois exemplos de vendas geram números diferentes (não caem na dedup)', () => {
    expect(corpo('VENDAS').numero).not.toBe(corpo('VENDAS').numero)
  })

  it('evento desconhecido cai no body genérico', () => {
    const body = corpo('EVENTO_NOVO')
    expect(body.pedido).toBeTruthy()
    expect(body.data).toBeTruthy()
  })

  it('falha gera a substring exata que o consumidor procura', () => {
    expect(gerarFalha()).toContain('"falhar":true')
  })

  it('pré-requisito só existe para evento conhecido', () => {
    expect(preRequisito('VENDAS')).toBeTruthy()
    expect(preRequisito('EVENTO_NOVO')).toBeNull()
  })

  it('analisarJson separa válido de inválido', () => {
    expect(analisarJson('{"a":1}').valido).toBe(true)
    const invalido = analisarJson('{"a":')
    expect(invalido.valido).toBe(false)
    expect(invalido.erro).toBeTruthy()
  })

  it('presets têm eventos e todos os bodies são JSON válido', () => {
    for (const preset of [cenarioFluxoCompleto(), cenarioRajada()]) {
      expect(preset.length).toBeGreaterThan(0)
      for (const linha of preset) {
        expect(() => JSON.parse(linha.body)).not.toThrow()
      }
    }
    expect(cenarioFluxoCompleto().map((linha) => linha.evento)).toEqual([
      'PRODUTOS',
      'ESTOQUE',
      'NOTA_FISCAL',
      'VENDAS',
    ])
  })
})
