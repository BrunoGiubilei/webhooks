import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, apiTexto, ErroDaApi } from './cliente'

function responder(corpo: string, status = 200) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => new Response(corpo, { status, headers: { 'Content-Type': 'application/json' } })),
  )
}

afterEach(() => {
  vi.unstubAllGlobals()
  sessionStorage.clear()
})

describe('api', () => {
  it('devolve o JSON tipado', async () => {
    responder('{"usuario":"admin","perfis":["ADMIN"]}')
    await expect(api('/api/sessao')).resolves.toEqual({ usuario: 'admin', perfis: ['ADMIN'] })
  })

  it('trata 202/204 sem corpo como undefined', async () => {
    responder('', 202)
    await expect(api('/api/webhooks', { method: 'POST' })).resolves.toBeUndefined()
  })

  it('converte erro em ErroDaApi com a mensagem do ErroApi', async () => {
    responder('{"status":401,"mensagem":"credenciais invalidas"}', 401)
    await expect(api('/api/sessao')).rejects.toMatchObject({
      name: 'ErroDaApi',
      status: 401,
      message: 'credenciais invalidas',
    })
  })

  it('usa o status quando a resposta de erro não é JSON', async () => {
    responder('<html>erro</html>', 500)
    const erro = await api('/api/qualquer').catch((e: unknown) => e)
    expect(erro).toBeInstanceOf(ErroDaApi)
    expect((erro as ErroDaApi).message).toBe('HTTP 500')
  })
})

describe('apiTexto', () => {
  it('devolve texto puro (scrape do Prometheus)', async () => {
    responder('webhook_status{status="3"} 9.0\n')
    await expect(apiTexto('/api/metricas/prometheus')).resolves.toContain('webhook_status')
  })
})
