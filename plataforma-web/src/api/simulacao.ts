import { api } from './cliente'

/** Espelha PedidoSimulacao.java. */
export interface PedidoSimulacao {
  taxa: number
  duracaoSegundos: number
  empresas: number
  percentualFalha: number
  percentualDuplicado: number
  semFalhas: boolean
}

/** Retrato da simulação. Espelha EstadoSimulacao.java (inicio/parametros podem ser null). */
export interface EstadoSimulacao {
  rodando: boolean
  enviados: number
  aceitos: number
  erros: number
  inicio: string | null
  parametros: PedidoSimulacao | null
}

export function consultarSimulacao(): Promise<EstadoSimulacao> {
  return api<EstadoSimulacao>('/api/simulacao')
}

export function iniciarSimulacao(pedido: PedidoSimulacao): Promise<EstadoSimulacao> {
  return api<EstadoSimulacao>('/api/simulacao', { method: 'POST', body: JSON.stringify(pedido) })
}

export function pararSimulacao(): Promise<EstadoSimulacao> {
  return api<EstadoSimulacao>('/api/simulacao', { method: 'DELETE' })
}
