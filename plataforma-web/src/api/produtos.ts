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

/** Espelha PedidoProduto.java: empresa + sku identificam o produto. */
export interface PedidoProduto {
  empresaId: number
  sku: string
  codbarras?: string
  nome: string
  unidade?: string
  ativo?: boolean
}

/** Empresa/sku sao identidade e nao mudam no PUT; "" limpa o codbarras. */
export interface AtualizacaoProduto {
  codbarras?: string
  nome?: string
  unidade?: string
  ativo?: boolean
}

export function criarProduto(pedido: PedidoProduto): Promise<ProdutoResumo> {
  return api<ProdutoResumo>('/api/produtos', { method: 'POST', body: JSON.stringify(pedido) })
}

export function atualizarProduto(id: number, atualizacao: AtualizacaoProduto): Promise<ProdutoResumo> {
  return api<ProdutoResumo>(`/api/produtos/${id}`, { method: 'PUT', body: JSON.stringify(atualizacao) })
}
