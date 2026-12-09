import { api } from './cliente'

/** Espelha PedidoEnvio.java: o body vai como texto, pois o HMAC cobre os bytes exatos. */
export interface PedidoEnvio {
  empresa: string
  erp: string
  evento: string
  body: string
}

/** A API resolve o segredo da integração, assina e publica no Kafka (202 sem corpo). */
export function enviarWebhook(pedido: PedidoEnvio): Promise<void> {
  return api<void>('/api/webhooks', { method: 'POST', body: JSON.stringify(pedido) })
}
