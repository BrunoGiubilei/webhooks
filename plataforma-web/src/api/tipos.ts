/** Corpo de erro da API (mesmo formato do ErroApi no Java). */
export interface ErroApi {
  status: number
  mensagem: string
}

/** Resposta de GET /api/sessao. */
export interface Sessao {
  usuario: string
  perfis: string[]
}
