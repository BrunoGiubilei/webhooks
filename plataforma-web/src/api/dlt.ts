import { api } from './cliente'

/** Uma mensagem parada em webhooks-dlt. O id e "particao-offset". Espelha MensagemDlt.java. */
export interface MensagemDlt {
  id: string
  particao: number
  offset: number
  chave: string
  body: string
  headers: Record<string, string>
  timestamp: string
}

/** Onde a mensagem reprocessada foi publicada de volta. */
export interface ResultadoReprocessamento {
  id: string
  topico: string
  particao: number
  offset: number
}

export function listarDlt(limite: number): Promise<MensagemDlt[]> {
  return api<MensagemDlt[]>(`/api/dlt?limite=${limite}`)
}

/** Republica na origem; a mensagem continua na DLT (Kafka nao apaga). ADMIN only na API. */
export function reprocessarDlt(id: string): Promise<ResultadoReprocessamento> {
  return api<ResultadoReprocessamento>(`/api/dlt/${encodeURIComponent(id)}/reprocessar`, {
    method: 'POST',
  })
}
