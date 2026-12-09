import { api } from './cliente'

/** Espelha ProdutoResumo.java. */
export interface ProdutoResumo {
  id: number
  empresaId: number
  empresa: string
  sku: string
  codbarras: string | null
  nome: string
  unidade: string
  ativo: boolean
  criadoEm: string
  atualizadoEm: string
}

export function listarProdutos(empresaId?: number): Promise<ProdutoResumo[]> {
  const qs = empresaId ? `?empresaId=${empresaId}` : ''
  return api<ProdutoResumo[]>(`/api/produtos${qs}`)
}
