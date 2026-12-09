import { useAutenticacao } from '../auth/contexto'

export function Inicio() {
  const { sessao } = useAutenticacao()

  return (
    <section>
      <h2 className="text-2xl font-semibold">Início</h2>
      <p className="mt-2 text-slate-600 dark:text-slate-400">
        Bem-vindo, <strong>{sessao?.usuario}</strong>.
      </p>
      <dl className="mt-6 grid max-w-md grid-cols-2 gap-3 text-sm">
        <dt className="text-slate-500">Usuário</dt>
        <dd className="font-medium">{sessao?.usuario}</dd>
        <dt className="text-slate-500">Perfis</dt>
        <dd className="font-medium">{sessao?.perfis.join(', ')}</dd>
      </dl>
      <p className="mt-6 max-w-2xl text-sm text-slate-500">
        Estes dados vêm de <code>GET /api/sessao</code> com HTTP Basic: o mesmo contrato que o
        Streamlit consome. As demais páginas chegam nas fases 2 e 3.
      </p>
    </section>
  )
}
