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

/** Espelha PedidoIntegracao.java: segredo omitido = a API gera (mostrado uma vez). */
export interface PedidoIntegracao {
  empresa: string
  erp: string
  segredo?: string
  ativo?: boolean
}

/** Rotacao de segredo e/ou ativar/desativar; campos nulos ficam como estao. */
export interface AtualizacaoIntegracao {
  segredo?: string
  ativo?: boolean
}

/** Espelha IntegracaoCriada.java: o segredo em texto aparece so nesta resposta. */
export interface IntegracaoCriada {
  integracao: IntegracaoResumo
  segredo: string
}

export function criarIntegracao(pedido: PedidoIntegracao): Promise<IntegracaoCriada> {
  return api<IntegracaoCriada>('/api/integracoes', { method: 'POST', body: JSON.stringify(pedido) })
}

export function atualizarIntegracao(
  id: number,
  atualizacao: AtualizacaoIntegracao,
): Promise<IntegracaoResumo> {
  return api<IntegracaoResumo>(`/api/integracoes/${id}`, {
    method: 'PUT',
    body: JSON.stringify(atualizacao),
  })
}
