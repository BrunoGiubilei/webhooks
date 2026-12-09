import { useEffect, useState } from 'react'

const CHAVE = 'plataforma.tema'
type Tema = 'claro' | 'escuro'

function temaInicial(): Tema {
  const guardado = localStorage.getItem(CHAVE)
  if (guardado === 'claro' || guardado === 'escuro') return guardado
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'escuro' : 'claro'
}

/** Aplica o tema antes do React renderizar (evita o "flash" claro no reload). */
export function aplicarTemaInicial() {
  document.documentElement.classList.toggle('dark', temaInicial() === 'escuro')
}

export function useTema() {
  const [tema, setTema] = useState<Tema>(temaInicial)

  useEffect(() => {
    document.documentElement.classList.toggle('dark', tema === 'escuro')
    localStorage.setItem(CHAVE, tema)
  }, [tema])

  return { tema, alternar: () => setTema((atual) => (atual === 'claro' ? 'escuro' : 'claro')) }
}
