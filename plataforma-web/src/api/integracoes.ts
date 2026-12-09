import { api } from './cliente'

/** Espelha IntegracaoResumo.java. O segredo nunca sai inteiro da API. */
export interface IntegracaoResumo {
  id: number
  empresa: string
  erp: string
  ativo: boolean
  segredoMascarado: string
  criadoEm: string
  atualizadoEm: string
}

export function listarIntegracoes(): Promise<IntegracaoResumo[]> {
  return api<IntegracaoResumo[]>('/api/integracoes')
}
