import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { mensagemDeErro } from '../api/cliente'
import { listarDlt, reprocessarDlt, type ResultadoReprocessamento } from '../api/dlt'
import { useAutenticacao } from '../auth/contexto'

const TAMANHOS = [25, 50, 100]
const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'medium' })

export function Dlt() {
  const { sessao } = useAutenticacao()
  const ehAdmin = sessao?.perfis.includes('ADMIN') ?? false
  const [limite, setLimite] = useState(50)
  const [ultimoResultado, setUltimoResultado] = useState<ResultadoReprocessamento | null>(null)
  const clienteDeConsultas = useQueryClient()

  const lista = useQuery({
    queryKey: ['dlt', limite],
    queryFn: () => listarDlt(limite),
  })

  const reprocessar = useMutation({
    mutationFn: reprocessarDlt,
    onSuccess: (resultado) => {
      setUltimoResultado(resultado)
      // O evento republicado vai voltar pelo consumidor: atualiza a tela de eventos.
      clienteDeConsultas.invalidateQueries({ queryKey: ['eventos'] })
    },
  })

  const classeBotao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">DLT (dead letter topic)</h2>
        <p className="mt-1 text-sm text-slate-500">
          Mensagens que esgotaram as tentativas em <code>webhooks-dlt</code>. Reprocessar republica
          na origem com os headers originais; a mensagem continua aqui (Kafka não apaga).
        </p>
      </div>

      <div className="flex items-center gap-3">
        <label className="text-sm">
          <span className="mr-2 font-medium">Limite</span>
          <select
            value={limite}
            onChange={(e) => setLimite(Number(e.target.value))}
            className="rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700"
          >
            {TAMANHOS.map((tamanho) => (
              <option key={tamanho} value={tamanho}>
                {tamanho}
              </option>
            ))}
          </select>
        </label>
        <button type="button" onClick={() => lista.refetch()} className={classeBotao}>
          Atualizar
        </button>
        {lista.data && <span className="text-sm text-slate-500">{lista.data.length} mensagem(ns)</span>}
      </div>

      {!ehAdmin && (
        <p className="rounded-md bg-amber-50 px-3 py-2 text-sm text-amber-800 dark:bg-amber-950 dark:text-amber-200">
          Seu perfil não é ADMIN: a leitura funciona, mas o reprocessamento será recusado pela API.
        </p>
      )}

      {reprocessar.isSuccess && ultimoResultado && (
        <p className="rounded-md bg-emerald-50 px-3 py-2 text-sm text-emerald-800 dark:bg-emerald-950 dark:text-emerald-200">
          Mensagem {ultimoResultado.id} republicada em <code>{ultimoResultado.topico}</code> (partição{' '}
          {ultimoResultado.particao}, offset {ultimoResultado.offset}).
        </p>
      )}
      {reprocessar.isError && (
        <p
          role="alert"
          className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300"
        >
          {mensagemDeErro(reprocessar.error)}
        </p>
      )}

      {lista.isLoading && <p className="text-sm text-slate-500">Carregando…</p>}
      {lista.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(lista.error)}
        </p>
      )}
      {lista.data?.length === 0 && <p className="text-sm text-slate-500">DLT vazia.</p>}

      <div className="space-y-3">
        {lista.data?.map((mensagem) => (
          <article
            key={mensagem.id}
            className="rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900"
          >
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="text-sm">
                <span className="font-mono font-medium">{mensagem.id}</span>
                <span className="ml-3 text-slate-500">{formatadorData.format(new Date(mensagem.timestamp))}</span>
                <span className="ml-3 text-slate-500">chave: {mensagem.chave}</span>
              </div>
              <button
                type="button"
                disabled={!ehAdmin || reprocessar.isPending}
                onClick={() => {
                  setUltimoResultado(null)
                  reprocessar.mutate(mensagem.id)
                }}
                className={classeBotao}
              >
                {reprocessar.isPending && reprocessar.variables === mensagem.id
                  ? 'Reprocessando…'
                  : 'Reprocessar'}
              </button>
            </div>

            <dl className="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-500">
              {Object.entries(mensagem.headers).map(([nome, valor]) => (
                <div key={nome} className="flex gap-1">
                  <dt className="font-mono">{nome}:</dt>
                  <dd>{valor}</dd>
                </div>
              ))}
            </dl>

            <details className="mt-2">
              <summary className="cursor-pointer text-sm text-slate-500">body</summary>
              <pre className="mt-1 overflow-x-auto rounded-md bg-slate-100 p-3 text-xs dark:bg-slate-950">
                {mensagem.body}
              </pre>
            </details>
          </article>
        ))}
      </div>
    </section>
  )
}
