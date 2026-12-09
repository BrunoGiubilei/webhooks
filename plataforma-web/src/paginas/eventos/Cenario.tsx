import { useQueryClient } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { enviarWebhook } from '../../api/envio'
import {
  dispararCenario,
  type LinhaCenario,
  type ModoCenario,
  type ResultadoEnvio,
} from './cenario'
import { botao, campo, cartao, primario } from './estilos'
import { cenarioFluxoCompleto, cenarioRajada, gerarExemplo, type LinhaExemplo } from './exemplos'

interface Props {
  empresa: string
  erp: string
  eventos: string[]
}

interface Linha extends LinhaCenario {
  /** Último body gerado automaticamente (para não sobrescrever edição manual). */
  bodyGerado: string
  enviando: boolean
  resultado?: ResultadoEnvio
}

export function Cenario({ empresa, erp, eventos }: Props) {
  const clienteDeConsultas = useQueryClient()
  const proximoId = useRef(1)
  const [linhas, setLinhas] = useState<Linha[]>([])
  const [modo, setModo] = useState<ModoCenario>('simultaneo')
  const [disparando, setDisparando] = useState(false)
  const [duracaoMs, setDuracaoMs] = useState<number | null>(null)

  const opcoesEvento = eventos.length > 0 ? eventos : ['PRODUTOS']
  const eventoPadrao = opcoesEvento.includes('PRODUTOS') ? 'PRODUTOS' : opcoesEvento[0]
  const destinoPronto = empresa !== '' && erp !== ''

  function montarLinha(evento: string, body?: string): Linha {
    const corpo = body ?? gerarExemplo(evento)
    return {
      id: proximoId.current++,
      evento,
      body: corpo,
      bodyGerado: corpo,
      enviando: false,
    }
  }

  function adicionar() {
    const linha = montarLinha(eventoPadrao)
    setLinhas((atuais) => [...atuais, linha])
  }

  function carregarPreset(exemplos: LinhaExemplo[], modoEscolhido: ModoCenario) {
    setModo(modoEscolhido)
    setDuracaoMs(null)
    setLinhas(exemplos.map((exemplo) => montarLinha(exemplo.evento, exemplo.body)))
  }

  function remover(id: number) {
    setLinhas((atuais) => atuais.filter((linha) => linha.id !== id))
  }

  function duplicar(linha: Linha) {
    const copia = montarLinha(linha.evento, linha.body)
    setLinhas((atuais) => [...atuais, copia])
  }

  function atualizar(id: number, mudanca: Partial<Omit<Linha, 'id'>>) {
    setLinhas((atuais) =>
      atuais.map((linha) =>
        linha.id === id ? { ...linha, ...mudanca, resultado: undefined } : linha,
      ),
    )
  }

  function trocarEvento(linha: Linha, evento: string) {
    const mudanca: Partial<Linha> = { evento }
    if (linha.body === linha.bodyGerado) {
      const body = gerarExemplo(evento)
      mudanca.body = body
      mudanca.bodyGerado = body
    }
    atualizar(linha.id, mudanca)
  }

  function aplicarExemplo(linha: Linha) {
    const body = gerarExemplo(linha.evento)
    atualizar(linha.id, { body, bodyGerado: body })
  }

  function limparResultados() {
    setDuracaoMs(null)
    setLinhas((atuais) =>
      atuais.map((linha) => ({ ...linha, resultado: undefined, enviando: false })),
    )
  }

  async function disparar() {
    if (!destinoPronto || linhas.length === 0 || disparando) return
    const inicio = performance.now()
    const copia: LinhaCenario[] = linhas.map(({ id, evento, body }) => ({ id, evento, body }))

    setDisparando(true)
    setDuracaoMs(null)
    setLinhas((atuais) =>
      atuais.map((linha) => ({ ...linha, resultado: undefined, enviando: true })),
    )

    await dispararCenario(
      copia,
      (linha) => enviarWebhook({ empresa, erp, evento: linha.evento, body: linha.body }),
      modo,
      (id, resultado) =>
        setLinhas((atuais) =>
          atuais.map((linha) =>
            linha.id === id ? { ...linha, resultado, enviando: false } : linha,
          ),
        ),
    )

    setDuracaoMs(Math.round(performance.now() - inicio))
    setDisparando(false)
    clienteDeConsultas.invalidateQueries({ queryKey: ['eventos'] })
    clienteDeConsultas.invalidateQueries({ queryKey: ['dlt'] })
    clienteDeConsultas.invalidateQueries({ queryKey: ['estoque'] })
  }

  const comResultado = linhas.filter((linha) => linha.resultado)
  const aceitos = comResultado.filter((linha) => linha.resultado?.ok).length
  const erros = comResultado.length - aceitos

  return (
    <div className={`${cartao} space-y-4`}>
      <div>
        <h3 className="font-medium">Cenário multi-evento</h3>
        <p className="text-sm text-slate-500">
          Monte uma fila de eventos (cada um com seu body) e dispare todos de uma vez ou em ordem.
          A chave Kafka é <code>empresa_erp_evento</code>: eventos iguais do mesmo destino entram
          na mesma partição e são processados em ordem; eventos diferentes podem processar em
          paralelo.
        </p>
      </div>

      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <fieldset className="flex flex-wrap items-center gap-3 text-sm">
          <legend className="sr-only">Modo de disparo</legend>
          <span className="font-medium">Modo:</span>
          <label className="flex items-center gap-1.5">
            <input
              type="radio"
              name="modo-cenario"
              checked={modo === 'simultaneo'}
              onChange={() => setModo('simultaneo')}
              disabled={disparando}
            />
            Simultâneo
          </label>
          <label className="flex items-center gap-1.5">
            <input
              type="radio"
              name="modo-cenario"
              checked={modo === 'sequencial'}
              onChange={() => setModo('sequencial')}
              disabled={disparando}
            />
            Em sequência
          </label>
        </fieldset>
        <span className="text-xs text-slate-500">
          {modo === 'simultaneo'
            ? 'todas as chamadas HTTP saem juntas (Promise.all).'
            : 'espera o 202 de cada evento antes de enviar o próximo (use quando um depende do outro).'}
        </span>
      </div>

      <div className="flex flex-wrap gap-2">
        <button
          type="button"
          onClick={() => carregarPreset(cenarioFluxoCompleto(), 'sequencial')}
          disabled={disparando}
          className={botao}
        >
          Fluxo completo (sequencial)
        </button>
        <button
          type="button"
          onClick={() => carregarPreset(cenarioRajada(), 'simultaneo')}
          disabled={disparando}
          className={botao}
        >
          Rajada simultânea
        </button>
        <button type="button" onClick={adicionar} disabled={disparando} className={botao}>
          + Adicionar evento
        </button>
      </div>

      {linhas.length === 0 ? (
        <p className="rounded-md border border-dashed border-slate-300 p-6 text-center text-sm text-slate-500 dark:border-slate-700">
          Nenhum evento no cenário. Carregue um exemplo acima ou adicione uma linha.
        </p>
      ) : (
        <ol className="space-y-3">
          {linhas.map((linha, indice) => {
            const numero = indice + 1
            return (
              <li
                key={linha.id}
                className="rounded-md border border-slate-200 p-3 dark:border-slate-800"
              >
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono text-xs text-slate-500">#{numero}</span>
                  <select
                    aria-label={`Evento do item ${numero}`}
                    value={linha.evento}
                    disabled={disparando}
                    onChange={(e) => trocarEvento(linha, e.target.value)}
                    className={campo}
                  >
                    {opcoesEvento.map((codigo) => (
                      <option key={codigo} value={codigo}>
                        {codigo}
                      </option>
                    ))}
                  </select>
                  <button
                    type="button"
                    onClick={() => aplicarExemplo(linha)}
                    disabled={disparando}
                    className={botao}
                  >
                    Exemplo
                  </button>
                  <button
                    type="button"
                    onClick={() => duplicar(linha)}
                    disabled={disparando}
                    className={botao}
                  >
                    Duplicar
                  </button>
                  <button
                    type="button"
                    onClick={() => remover(linha.id)}
                    disabled={disparando}
                    className={botao}
                  >
                    Remover
                  </button>

                  <span className="ml-auto">
                    {linha.enviando && (
                      <span className="rounded-full bg-indigo-100 px-2 py-0.5 text-xs font-medium text-indigo-800 dark:bg-indigo-900 dark:text-indigo-200">
                        enviando…
                      </span>
                    )}
                    {linha.resultado && (
                      <span
                        className={`rounded-full px-2 py-0.5 text-xs font-medium ${
                          linha.resultado.ok
                            ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200'
                            : 'bg-red-100 text-red-800 dark:bg-red-900 dark:text-red-200'
                        }`}
                      >
                        {linha.resultado.ok ? '202 aceito' : 'erro'} · {linha.resultado.ms} ms
                      </span>
                    )}
                  </span>
                </div>

                <textarea
                  aria-label={`Body do item ${numero}`}
                  value={linha.body}
                  disabled={disparando}
                  onChange={(e) => atualizar(linha.id, { body: e.target.value })}
                  rows={5}
                  spellCheck={false}
                  className={`${campo} mt-2 w-full font-mono text-xs`}
                />

                {linha.resultado && !linha.resultado.ok && (
                  <p className="mt-1 text-xs text-red-600">{linha.resultado.mensagem}</p>
                )}
              </li>
            )
          })}
        </ol>
      )}

      <div className="flex flex-wrap items-center gap-3">
        <button
          type="button"
          onClick={disparar}
          disabled={disparando || linhas.length === 0 || !destinoPronto}
          className={primario}
        >
          {disparando
            ? 'Disparando…'
            : `Disparar ${linhas.length} evento${linhas.length === 1 ? '' : 's'}`}
        </button>
        <button
          type="button"
          onClick={limparResultados}
          disabled={disparando || comResultado.length === 0}
          className={botao}
        >
          Limpar resultados
        </button>
        {!destinoPronto && (
          <span className="text-xs text-amber-600">
            escolha empresa e ERP no destino (ou cadastre uma integração)
          </span>
        )}
      </div>

      {comResultado.length > 0 && !disparando && (
        <dl className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">eventos</dt>
            <dd className="text-xl font-semibold tabular-nums">{linhas.length}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">aceitos</dt>
            <dd className="text-xl font-semibold tabular-nums text-emerald-600">{aceitos}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">erros</dt>
            <dd className="text-xl font-semibold tabular-nums text-red-600">{erros}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">tempo total</dt>
            <dd className="text-xl font-semibold tabular-nums">
              {duracaoMs === null ? '…' : `${duracaoMs} ms`}
            </dd>
          </div>
        </dl>
      )}
    </div>
  )
}
