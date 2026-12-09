import { api } from './cliente'

/** Espelha UsuarioResumo.java: nunca inclui o hash da senha. */
export interface UsuarioResumo {
  id: number
  nome: string
  ativo: boolean
  perfis: string[]
  criadoEm: string
  atualizadoEm: string
}

/** Espelha PedidoUsuario.java: senha em texto; o servidor transforma em BCrypt. */
export interface PedidoUsuario {
  nome: string
  senha: string
  perfis: string[]
  ativo?: boolean
}

/** Alteracao parcial: senha nula nao troca a senha. */
export interface AtualizacaoUsuario {
  senha?: string
  ativo?: boolean
  perfis?: string[]
}

export const PERFIS = ['ADMIN', 'OPERADOR'] as const

export const listarUsuarios = () => api<UsuarioResumo[]>('/api/usuarios')

export const criarUsuario = (pedido: PedidoUsuario) =>
  api<UsuarioResumo>('/api/usuarios', { method: 'POST', body: JSON.stringify(pedido) })

export const atualizarUsuario = (id: number, atualizacao: AtualizacaoUsuario) =>
  api<UsuarioResumo>(`/api/usuarios/${id}`, {
    method: 'PUT',
    body: JSON.stringify(atualizacao),
  })
