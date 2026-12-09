import { api } from './cliente'

/** Linha da listagem (sem request/response completos). Espelha EventoResumo.java. */
export interface EventoResumo {
  id: number
  empresa: string
  erp: string
  evento: string
  status: number
  tentativas: number
  kafkaParticao: number
  kafkaOffset: number
  criadoEm: string
}

/** Um evento completo. Espelha EventoDetalhe.java. */
export interface EventoDetalhe {
  id: number
  empresa: string
  erp: string
  evento: string
  hashBody: string
  request: string
  response: string | null
  status: number
  tentativas: number
  agendadoPara: string
  kafkaParticao: number
  kafkaOffset: number
  criadoEm: string
  atualizadoEm: string
}

/** Página da listagem: itens + total que casa com o filtro (para o "N de M"). */
export interface RespostaEventos {
  itens: EventoResumo[]
  total: number
  limite: number
  offset: number
}

/** Contagem por status, igual ao ResumoStatus.java. */
export interface ResumoStatus {
  porStatus: Record<string, number>
  total: number
}

export interface OpcaoIntegracao {
  empresa: string
  erp: string
}

export interface OpcoesEventos {
  empresas: string[]
  erps: string[]
  eventos: string[]
  integracoes: OpcaoIntegracao[]
}

export interface FiltroEventos {
  status: number[]
  empresa: string
  erp: string
  evento: string
  texto: string
  limite: number
  offset: number
}

export function filtroInicial(limite = 50): FiltroEventos {
  return { status: [], empresa: '', erp: '', evento: '', texto: '', limite, offset: 0 }
}

function parametros(filtro: FiltroEventos): string {
  const p = new URLSearchParams()
  // Lista vira repetição: status=3&status=5 (o mesmo do console em Python).
  for (const s of filtro.status) p.append('status', String(s))
  if (filtro.empresa) p.set('empresa', filtro.empresa)
  if (filtro.erp) p.set('erp', filtro.erp)
  if (filtro.evento) p.set('evento', filtro.evento)
  if (filtro.texto) p.set('texto', filtro.texto)
  p.set('limite', String(filtro.limite))
  p.set('offset', String(filtro.offset))
  return p.toString()
}

export function listarEventos(filtro: FiltroEventos): Promise<RespostaEventos> {
  return api<RespostaEventos>(`/api/eventos?${parametros(filtro)}`)
}

export function buscarEvento(id: number): Promise<EventoDetalhe> {
  return api<EventoDetalhe>(`/api/eventos/${id}`)
}

export function buscarResumo(): Promise<ResumoStatus> {
  return api<ResumoStatus>('/api/eventos/resumo')
}

export function buscarOpcoes(): Promise<OpcoesEventos> {
  return api<OpcoesEventos>('/api/eventos/opcoes')
}
