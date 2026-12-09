import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { api } from '../api/cliente'
import type { Sessao } from '../api/tipos'
import { lerCredenciais, salvarCredenciais, type Credenciais } from './credenciais'

interface Autenticacao {
  sessao: Sessao | null
  carregando: boolean
  entrar: (credenciais: Credenciais) => Promise<void>
  sair: () => void
}

const Contexto = createContext<Autenticacao | null>(null)

export function ProvedorAutenticacao({ children }: { children: ReactNode }) {
  const [sessao, setSessao] = useState<Sessao | null>(null)
  const [carregando, setCarregando] = useState(true)

  // Ao abrir/renovar a pagina: se ha credenciais na sessao, confirma com a API.
  useEffect(() => {
    if (!lerCredenciais()) {
      setCarregando(false)
      return
    }
    api<Sessao>('/api/sessao')
      .then(setSessao)
      .catch(() => salvarCredenciais(null))
      .finally(() => setCarregando(false))
  }, [])

  // Valida antes de manter: senha errada nao fica presa na sessao.
  async function entrar(credenciais: Credenciais) {
    const anterior = lerCredenciais()
    salvarCredenciais(credenciais)
    try {
      setSessao(await api<Sessao>('/api/sessao'))
    } catch (erro) {
      salvarCredenciais(anterior)
      throw erro
    }
  }

  function sair() {
    salvarCredenciais(null)
    setSessao(null)
  }

  return <Contexto.Provider value={{ sessao, carregando, entrar, sair }}>{children}</Contexto.Provider>
}

export function useAutenticacao(): Autenticacao {
  const valor = useContext(Contexto)
  if (!valor) throw new Error('useAutenticacao precisa estar dentro de ProvedorAutenticacao')
  return valor
}
