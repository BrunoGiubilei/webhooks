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

/** Espelha ErpResumo.java. */
export interface ErpResumo {
  id: number
  codigo: string
  nome: string
  ativo: boolean
  criadoEm: string
}

/** Espelha EventoCatalogoResumo.java: o catalogo de tipos de evento (ativo trava o seletor). */
export interface EventoCatalogoResumo {
  id: number
  codigo: string
  nome: string
  descricao: string | null
  ativo: boolean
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

// ------------------------------------------------------------------------ pedidos

export interface PedidoEmpresa {
  nome: string
  cnpj?: string
  permitirEstoqueNegativo?: boolean
  ativo?: boolean
}

export interface PedidoErp {
  codigo: string
  nome: string
  ativo?: boolean
}

export interface PedidoEventoCatalogo {
  codigo: string
  nome: string
  descricao?: string
  ativo?: boolean
}

export interface PedidoDeposito {
  empresaId: number
  codigo: string
  nome: string
  ativo?: boolean
}

/** PUT de deposito nao troca a empresa: o deposito pertence a ela. */
export interface AtualizacaoDeposito {
  codigo: string
  nome: string
  ativo?: boolean
}

// ---------------------------------------------------------------------------- api

const json = (corpo: unknown): RequestInit => ({ method: 'POST', body: JSON.stringify(corpo) })
const put = (corpo: unknown): RequestInit => ({ method: 'PUT', body: JSON.stringify(corpo) })

export const listarEmpresas = () => api<EmpresaResumo[]>('/api/cadastros/empresas')
export const criarEmpresa = (pedido: PedidoEmpresa) =>
  api<EmpresaResumo>('/api/cadastros/empresas', json(pedido))
export const atualizarEmpresa = (id: number, pedido: PedidoEmpresa) =>
  api<EmpresaResumo>(`/api/cadastros/empresas/${id}`, put(pedido))

export const listarErps = () => api<ErpResumo[]>('/api/cadastros/erps')
export const criarErp = (pedido: PedidoErp) => api<ErpResumo>('/api/cadastros/erps', json(pedido))
export const atualizarErp = (id: number, pedido: PedidoErp) =>
  api<ErpResumo>(`/api/cadastros/erps/${id}`, put(pedido))

export const listarEventosCatalogo = () => api<EventoCatalogoResumo[]>('/api/cadastros/eventos')
export const criarEventoCatalogo = (pedido: PedidoEventoCatalogo) =>
  api<EventoCatalogoResumo>('/api/cadastros/eventos', json(pedido))
export const atualizarEventoCatalogo = (id: number, pedido: PedidoEventoCatalogo) =>
  api<EventoCatalogoResumo>(`/api/cadastros/eventos/${id}`, put(pedido))

export const listarDepositos = () => api<DepositoResumo[]>('/api/cadastros/depositos')
export const criarDeposito = (pedido: PedidoDeposito) =>
  api<DepositoResumo>('/api/cadastros/depositos', json(pedido))
export const atualizarDeposito = (id: number, atualizacao: AtualizacaoDeposito) =>
  api<DepositoResumo>(`/api/cadastros/depositos/${id}`, put(atualizacao))
