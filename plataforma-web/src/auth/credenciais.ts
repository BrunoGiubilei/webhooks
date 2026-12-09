export interface Credenciais {
  usuario: string
  senha: string
}

const CHAVE = 'plataforma.credenciais'

// sessionStorage: some ao fechar a aba, como o plano pede ("so na sessao do navegador").
export function lerCredenciais(): Credenciais | null {
  const bruto = sessionStorage.getItem(CHAVE)
  return bruto ? (JSON.parse(bruto) as Credenciais) : null
}

export function salvarCredenciais(credenciais: Credenciais | null) {
  if (credenciais) sessionStorage.setItem(CHAVE, JSON.stringify(credenciais))
  else sessionStorage.removeItem(CHAVE)
}

/** Base64 correto para acentos: btoa sozinho so aceita latin1. */
export function codificarBase64(texto: string): string {
  const bytes = new TextEncoder().encode(texto)
  return btoa(String.fromCharCode(...bytes))
}
