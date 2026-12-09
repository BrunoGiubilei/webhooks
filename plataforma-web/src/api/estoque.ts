import { api } from './cliente'

/** Espelha SaldoEstoque.java: saldo materializado por produto/depósito. */
export interface SaldoEstoque {
  produtoId: number
  empresa: string
  sku: string
  produto: string
  depositoId: number
  deposito: string
  quantidade: number
  atualizadoEm: string
}

/** Uma linha do ledger. Espelha MovimentacaoResumo.java. */
export interface MovimentacaoResumo {
  id: number
  webhookId: number
  empresa: string
  sku: string
  produto: string
  deposito: string
  tipo: string
  quantidade: number
  saldoAnterior: number
  saldoNovo: number
  motivo: string
  documento: string
  ocorridoEm: string | null
  criadoEm: string
}

export function consultarSaldos(empresaId?: number, depositoId?: number): Promise<SaldoEstoque[]> {
  const p = new URLSearchParams()
  if (empresaId) p.set('empresaId', String(empresaId))
  if (depositoId) p.set('depositoId', String(depositoId))
  const qs = p.toString()
  return api<SaldoEstoque[]>(`/api/estoque${qs ? `?${qs}` : ''}`)
}

export function consultarMovimentacoes(filtro: {
  empresaId?: number
  produtoId?: number
  limite: number
}): Promise<MovimentacaoResumo[]> {
  const p = new URLSearchParams({ limite: String(filtro.limite) })
  if (filtro.empresaId) p.set('empresaId', String(filtro.empresaId))
  if (filtro.produtoId) p.set('produtoId', String(filtro.produtoId))
  return api<MovimentacaoResumo[]>(`/api/estoque/movimentacoes?${p}`)
}
