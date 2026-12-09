import { codificarBase64, lerCredenciais } from '../auth/credenciais'
import type { ErroApi } from './tipos'

export class ErroDaApi extends Error {
  readonly status: number

  constructor(status: number, mensagem: string) {
    super(mensagem)
    this.name = 'ErroDaApi'
    this.status = status
  }
}

/**
 * Wrapper de fetch para a API:
 * - manda HTTP Basic com as credenciais guardadas na sessao do navegador;
 * - converte qualquer erro no ErroApi {status, mensagem} que o backend devolve;
 * - caminhos relativos funcionam em dev (proxy do Vite) e em producao (mesma origem).
 */
export async function api<T>(caminho: string, init: RequestInit = {}): Promise<T> {
  const cabecalhos = new Headers(init.headers)
  const credenciais = lerCredenciais()
  if (credenciais) {
    cabecalhos.set('Authorization', `Basic ${codificarBase64(`${credenciais.usuario}:${credenciais.senha}`)}`)
  }
  if (init.body !== undefined && !cabecalhos.has('Content-Type')) {
    cabecalhos.set('Content-Type', 'application/json')
  }

  const resposta = await fetch(caminho, { ...init, headers: cabecalhos })

  if (!resposta.ok) {
    let mensagem = `HTTP ${resposta.status}`
    try {
      const erro = (await resposta.json()) as ErroApi
      if (erro?.mensagem) mensagem = erro.mensagem
    } catch {
      // resposta sem JSON: fica o status mesmo
    }
    throw new ErroDaApi(resposta.status, mensagem)
  }

  // 202/204 podem vir sem corpo: só tenta JSON quando ha texto.
  const texto = await resposta.text()
  return (texto ? JSON.parse(texto) : undefined) as T
}

/** Mensagem pronta para a tela: a do ErroApi quando existe, outra quando e falha de rede. */
export function mensagemDeErro(erro: unknown): string {
  return erro instanceof ErroDaApi ? erro.message : 'Não foi possível falar com a API'
}
