import { describe, expect, it } from 'vitest'
import { codificarBase64, lerCredenciais, salvarCredenciais } from './credenciais'

describe('credenciais', () => {
  it('guarda na sessão e lê de volta', () => {
    salvarCredenciais({ usuario: 'admin', senha: 'segredo' })
    expect(lerCredenciais()).toEqual({ usuario: 'admin', senha: 'segredo' })
  })

  it('null limpa a sessão', () => {
    salvarCredenciais({ usuario: 'admin', senha: 'segredo' })
    salvarCredenciais(null)
    expect(lerCredenciais()).toBeNull()
  })

  it('codifica em base64 mantendo acentos (UTF-8, não latin1)', () => {
    const codificado = codificarBase64('josé:senhaçã')
    // atob devolve os bytes como latin1: para texto UTF-8 é preciso decodificar de novo.
    const bytes = Uint8Array.from(atob(codificado), (c) => c.charCodeAt(0))
    expect(new TextDecoder().decode(bytes)).toBe('josé:senhaçã')
  })
})
