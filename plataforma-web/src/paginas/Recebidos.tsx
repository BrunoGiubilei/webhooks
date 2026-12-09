import { useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { mensagemDeErro } from '../api/cliente'
import {
  buscarEvento,
  buscarOpcoes,
  buscarResumo,
  filtroInicial,
  listarEventos,
  type FiltroEventos,
} from '../api/eventos'
import { StatusEvento, rotuloStatus } from '../componentes/StatusEvento'

const TAMANHOS_PAGINA = [25, 50, 100]
const STATUS = [1, 2, 3, 4, 5]

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'medium' })

function formatarData(iso: string): string {
  return formatadorData.format(new Date(iso))
}

export function Recebidos() {
  // Rascunho do formulário x filtro aplicado: a query só refaz quando "Filtrar".
  const [rascunho, setRascunho] = useState<FiltroEventos>(() => filtroInicial())
  const [filtro, setFiltro] = useState<FiltroEventos>(() => filtroInicial())
  const [selecionado, setSelecionado] = useState<number | null>(null)

  const opcoes = useQuery({ queryKey: ['eventos', 'opcoes'], queryFn: buscarOpcoes })
  const resumo = useQuery({ queryKey: ['eventos', 'resumo'], queryFn: buscarResumo })
  const pagina = useQuery({
    queryKey: ['eventos', 'lista', filtro],
    queryFn: () => listarEventos(filtro),
    // Mantém a tabela anterior visível enquanto a próxima página carrega.
    placeholderData: (anterior) => anterior,
  })
  const detalhe = useQuery({
    queryKey: ['eventos', 'detalhe', selecionado],
    queryFn: () => buscarEvento(selecionado!),
    enabled: selecionado !== null,
  })

  function alterar(parcial: Partial<FiltroEventos>) {
    setRascunho((atual) => ({ ...atual, ...parcial }))
  }

  function alternarStatus(status: number) {
    alterar({
      status: rascunho.status.includes(status)
        ? rascunho.status.filter((s) => s !== status)
        : [...rascunho.status, status],
    })
  }

  function aplicar(evento: FormEvent) {
    evento.preventDefault()
    setFiltro({ ...rascunho, offset: 0 })
  }

  function limpar() {
    const vazio = filtroInicial(rascunho.limite)
    setRascunho(vazio)
    setFiltro(vazio)
  }

  function irPara(offset: number) {
    setFiltro((atual) => ({ ...atual, offset }))
  }

  const total = pagina.data?.total ?? 0
  const limite = pagina.data?.limite ?? filtro.limite
  const offset = pagina.data?.offset ?? filtro.offset
  const inicio = total === 0 ? 0 : offset + 1
  const fim = Math.min(offset + limite, total)

  const classeCampo =
    'rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm outline-none focus:border-indigo-500 dark:border-slate-700'
  const classeBotao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Eventos recebidos</h2>
        <p className="mt-1 text-sm text-slate-500">
          Tabela <code>webhook</code>: cada linha é uma mensagem do Kafka já registrada no Postgres.
        </p>
      </div>

      {/* Resumo por status: mesma contagem do banco que o painel compara com o counter. */}
      <div className="flex flex-wrap gap-2">
        {STATUS.map((status) => (
          <div
            key={status}
            className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 dark:border-slate-800 dark:bg-slate-900"
          >
            <StatusEvento status={status} />
            <span className="text-lg font-semibold tabular-nums">
              {resumo.data?.porStatus[String(status)] ?? 0}
            </span>
          </div>
        ))}
        <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 dark:border-slate-800 dark:bg-slate-900">
          <span className="text-xs font-medium text-slate-500">total</span>
          <span className="text-lg font-semibold tabular-nums">{resumo.data?.total ?? 0}</span>
        </div>
      </div>

      <form
        onSubmit={aplicar}
        className="flex flex-wrap items-end gap-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900"
      >
        <fieldset className="text-sm">
          <legend className="mb-1 font-medium">Status</legend>
          <div className="flex flex-wrap gap-2">
            {STATUS.map((status) => (
              <label key={status} className="flex items-center gap-1">
                <input
                  type="checkbox"
                  checked={rascunho.status.includes(status)}
                  onChange={() => alternarStatus(status)}
                />
                {rotuloStatus(status)}
              </label>
            ))}
          </div>
        </fieldset>

        <label className="text-sm">
          <span className="mb-1 block font-medium">Empresa</span>
          <select
            value={rascunho.empresa}
            onChange={(e) => alterar({ empresa: e.target.value })}
            className={classeCampo}
          >
            <option value="">todas</option>
            {opcoes.data?.empresas.map((empresa) => (
              <option key={empresa} value={empresa}>
                {empresa}
              </option>
            ))}
          </select>
        </label>

        <label className="text-sm">
          <span className="mb-1 block font-medium">ERP</span>
          <select value={rascunho.erp} onChange={(e) => alterar({ erp: e.target.value })} className={classeCampo}>
            <option value="">todos</option>
            {opcoes.data?.erps.map((erp) => (
              <option key={erp} value={erp}>
                {erp}
              </option>
            ))}
          </select>
        </label>

        <label className="text-sm">
          <span className="mb-1 block font-medium">Evento</span>
          <select
            value={rascunho.evento}
            onChange={(e) => alterar({ evento: e.target.value })}
            className={classeCampo}
          >
            <option value="">todos</option>
            {opcoes.data?.eventos.map((evento) => (
              <option key={evento} value={evento}>
                {evento}
              </option>
            ))}
          </select>
        </label>

        <label className="min-w-48 flex-1 text-sm">
          <span className="mb-1 block font-medium">Texto</span>
          <input
            value={rascunho.texto}
            onChange={(e) => alterar({ texto: e.target.value })}
            placeholder="busca no request"
            className={`${classeCampo} w-full`}
          />
        </label>

        <label className="text-sm">
          <span className="mb-1 block font-medium">Por página</span>
          <select
            value={rascunho.limite}
            onChange={(e) => alterar({ limite: Number(e.target.value) })}
            className={classeCampo}
          >
            {TAMANHOS_PAGINA.map((tamanho) => (
              <option key={tamanho} value={tamanho}>
                {tamanho}
              </option>
            ))}
          </select>
        </label>

        <div className="flex gap-2">
          <button type="submit" className="rounded-md bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-700">
            Filtrar
          </button>
          <button type="button" onClick={limpar} className={classeBotao}>
            Limpar
          </button>
        </div>
      </form>

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        {pagina.isLoading && <p className="p-6 text-sm text-slate-500">Carregando…</p>}

        {pagina.isError && (
          <p role="alert" className="m-4 rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
            {mensagemDeErro(pagina.error)}
          </p>
        )}

        {pagina.data && pagina.data.itens.length === 0 && (
          <p className="p-6 text-sm text-slate-500">Nenhum evento com esses filtros.</p>
        )}

        {pagina.data && pagina.data.itens.length > 0 && (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
              <tr>
                <th className="px-3 py-2">#</th>
                <th className="px-3 py-2">Status</th>
                <th className="px-3 py-2">Empresa / ERP / Evento</th>
                <th className="px-3 py-2">Kafka</th>
                <th className="px-3 py-2">Tent.</th>
                <th className="px-3 py-2">Criado em</th>
              </tr>
            </thead>
            <tbody>
              {pagina.data.itens.map((item) => (
                <tr
                  key={item.id}
                  onClick={() => setSelecionado(item.id)}
                  className="cursor-pointer border-b border-slate-100 last:border-0 hover:bg-slate-50 dark:border-slate-800 dark:hover:bg-slate-800/50"
                >
                  <td className="px-3 py-2">
                    <button
                      type="button"
                      onClick={() => setSelecionado(item.id)}
                      className="font-mono text-xs text-indigo-600 hover:underline dark:text-indigo-400"
                    >
                      {item.id}
                    </button>
                  </td>
                  <td className="px-3 py-2">
                    <StatusEvento status={item.status} />
                  </td>
                  <td className="px-3 py-2">
                    <div className="font-medium">
                      {item.empresa} · {item.erp}
                    </div>
                    <div className="text-xs text-slate-500">{item.evento}</div>
                  </td>
                  <td className="px-3 py-2 font-mono text-xs">
                    p{item.kafkaParticao} / o{item.kafkaOffset}
                  </td>
                  <td className="px-3 py-2 tabular-nums">{item.tentativas}</td>
                  <td className="px-3 py-2 text-xs text-slate-500">{formatarData(item.criadoEm)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}

        <div className="flex items-center justify-between border-t border-slate-200 px-3 py-2 text-sm dark:border-slate-800">
          <span className="text-slate-500">
            {inicio}–{fim} de {total}
          </span>
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => irPara(Math.max(0, offset - limite))}
              disabled={offset === 0}
              className={classeBotao}
            >
              Anterior
            </button>
            <button
              type="button"
              onClick={() => irPara(offset + limite)}
              disabled={offset + limite >= total}
              className={classeBotao}
            >
              Próxima
            </button>
          </div>
        </div>
      </div>

      {selecionado !== null && (
        <div
          className="fixed inset-0 z-50 flex justify-end bg-black/40"
          onClick={() => setSelecionado(null)}
        >
          <aside
            className="h-full w-full max-w-2xl overflow-y-auto bg-white p-6 shadow-xl dark:bg-slate-900"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-4">
              <h3 className="text-xl font-semibold">Evento #{selecionado}</h3>
              <button type="button" onClick={() => setSelecionado(null)} className={classeBotao}>
                Fechar
              </button>
            </div>

            {detalhe.isLoading && <p className="mt-4 text-sm text-slate-500">Carregando…</p>}
            {detalhe.isError && (
              <p role="alert" className="mt-4 rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
                {mensagemDeErro(detalhe.error)}
              </p>
            )}
            {detalhe.data && (
              <div className="mt-4 space-y-4 text-sm">
                <dl className="grid grid-cols-[10rem_1fr] gap-x-3 gap-y-1.5">
                  <dt className="text-slate-500">Status</dt>
                  <dd>
                    <StatusEvento status={detalhe.data.status} />
                  </dd>
                  <dt className="text-slate-500">Empresa / ERP / Evento</dt>
                  <dd>
                    {detalhe.data.empresa} · {detalhe.data.erp} · {detalhe.data.evento}
                  </dd>
                  <dt className="text-slate-500">Kafka</dt>
                  <dd className="font-mono text-xs">
                    partição {detalhe.data.kafkaParticao} / offset {detalhe.data.kafkaOffset}
                  </dd>
                  <dt className="text-slate-500">Tentativas</dt>
                  <dd>{detalhe.data.tentativas}</dd>
                  <dt className="text-slate-500">Criado em</dt>
                  <dd>{formatarData(detalhe.data.criadoEm)}</dd>
                  <dt className="text-slate-500">Atualizado em</dt>
                  <dd>{formatarData(detalhe.data.atualizadoEm)}</dd>
                  <dt className="text-slate-500">Agendado para</dt>
                  <dd>{formatarData(detalhe.data.agendadoPara)}</dd>
                  <dt className="text-slate-500">Hash do body</dt>
                  <dd className="break-all font-mono text-xs">{detalhe.data.hashBody}</dd>
                </dl>

                <div>
                  <h4 className="mb-1 font-medium">Request</h4>
                  <pre className="overflow-x-auto rounded-md bg-slate-100 p-3 text-xs dark:bg-slate-950">
                    {detalhe.data.request}
                  </pre>
                </div>
                <div>
                  <h4 className="mb-1 font-medium">Response</h4>
                  <pre className="overflow-x-auto rounded-md bg-slate-100 p-3 text-xs dark:bg-slate-950">
                    {detalhe.data.response ?? '(vazio)'}
                  </pre>
                </div>
              </div>
            )}
          </aside>
        </div>
      )}
    </section>
  )
}
