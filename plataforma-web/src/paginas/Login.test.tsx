import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ProvedorAutenticacao } from '../auth/contexto'
import { Login } from './Login'

function responderSessao(corpo: unknown, status: number) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => new Response(JSON.stringify(corpo), { status })),
  )
}

function montar() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <ProvedorAutenticacao>
        <Routes>
          <Route path="/login" element={<Login />} />
          <Route path="/" element={<p>página inicial</p>} />
        </Routes>
      </ProvedorAutenticacao>
    </MemoryRouter>,
  )
}

async function preencherEEnviar() {
  const usuario = userEvent.setup()
  await usuario.type(screen.getByLabelText('Usuário'), 'admin')
  await usuario.type(screen.getByLabelText('Senha'), 'admin123')
  await usuario.click(screen.getByRole('button', { name: 'Entrar' }))
}

afterEach(() => {
  vi.unstubAllGlobals()
  sessionStorage.clear()
})

describe('Login', () => {
  it('com credenciais válidas navega para a página inicial', async () => {
    responderSessao({ usuario: 'admin', perfis: ['ADMIN'] }, 200)
    montar()
    await preencherEEnviar()
    expect(await screen.findByText('página inicial')).toBeInTheDocument()
  })

  it('mostra a mensagem do ErroApi quando a API recusa', async () => {
    responderSessao({ status: 401, mensagem: 'Unauthorized' }, 401)
    montar()
    await preencherEEnviar()
    expect(await screen.findByRole('alert')).toHaveTextContent('Unauthorized')
    // Senha errada não fica guardada na sessão do navegador.
    expect(sessionStorage.getItem('plataforma.credenciais')).toBeNull()
  })
})
