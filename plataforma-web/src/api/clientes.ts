import { api } from './cliente'

/** Espelha ClienteFinalResumo.java: documento normalizado (so digitos). */
export interface ClienteFinalResumo {
  id: number
  empresaId: number
  empresa: string
  documento: string
  nome: string
  status: string
  clienteExternoId: string | null
  criadoEm: string
  atualizadoEm: string
}

/** Espelha PedidoClienteFinal.java: status omitido vira PROVISORIO. */
export interface PedidoClienteFinal {
  empresaId: number
  documento: string
  nome: string
  clienteExternoId?: string
  status?: string
}

/** Alteracao parcial: nome e/ou status; campos nulos ficam como estao. */
export interface AtualizacaoClienteFinal {
  nome?: string
  status?: string
}

export const STATUS_CLIENTE = ['PROVISORIO', 'ATIVO', 'INATIVO'] as const

export function listarClientesFinais(empresaId?: number): Promise<ClienteFinalResumo[]> {
  const qs = empresaId ? `?empresaId=${empresaId}` : ''
  return api<ClienteFinalResumo[]>(`/api/clientes-finais${qs}`)
}

export function criarClienteFinal(pedido: PedidoClienteFinal): Promise<ClienteFinalResumo> {
  return api<ClienteFinalResumo>('/api/clientes-finais', {
    method: 'POST',
    body: JSON.stringify(pedido),
  })
}

export function atualizarClienteFinal(
  id: number,
  atualizacao: AtualizacaoClienteFinal,
): Promise<ClienteFinalResumo> {
  return api<ClienteFinalResumo>(`/api/clientes-finais/${id}`, {
    method: 'PUT',
    body: JSON.stringify(atualizacao),
  })
}
