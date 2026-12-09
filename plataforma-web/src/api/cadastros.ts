import { api } from './cliente'

/** Espelha EmpresaResumo.java. */
export interface EmpresaResumo {
  id: number
  nome: string
  cnpj: string | null
  permitirEstoqueNegativo: boolean
  ativo: boolean
  criadoEm: string
  atualizadoEm: string
}

/** Espelha DepositoResumo.java. */
export interface DepositoResumo {
  id: number
  empresaId: number
  empresa: string
  codigo: string
  nome: string
  ativo: boolean
  criadoEm: string
}

export function listarEmpresas(): Promise<EmpresaResumo[]> {
  return api<EmpresaResumo[]>('/api/cadastros/empresas')
}

export function listarDepositos(): Promise<DepositoResumo[]> {
  return api<DepositoResumo[]>('/api/cadastros/depositos')
}
