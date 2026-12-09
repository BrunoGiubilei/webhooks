import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { mensagemDeErro } from '../../api/cliente'
import { enviarWebhook } from '../../api/envio'
import { botao, campo, cartao, primario } from './estilos'
import { analisarJson, EXEMPLOS_BODY, gerarExemplo, gerarFalha, preRequisito } from './exemplos'

interface Props {
  empresa: string
  erp: string
  eventos: string[]
}

export function EnvioUnico({ empresa, erp, eventos }: Props) {
  const clienteDeConsultas = useQueryClient()
  // Sem catálogo carregado, oferece ao menos um evento conhecido.
  const opcoesEvento = eventos.length > 0 ? eventos : ['PRODUTOS']
  const eventoInicial = opcoesEvento.includes('PRODUTOS') ? 'PRODUTOS' : opcoesEvento[0]

  const [evento, setEvento] = useState(eventoInicial)
  const [body, setBody] = useState(() => gerarExemplo(eventoInicial))
  // Último body gerado automaticamente: enquanto o textarea tiver exatamente
  // isso, trocar o evento pode substituir; se o Bruno editou, preserva.
  const [bodyGerado, setBodyGerado] = useState(body)

  const eventoAtual = opcoesEvento.includes(evento) ? evento : opcoesEvento[0]
  const situacao = analisarJson(body)
  const destinoPronto = empresa !== '' && erp !== ''

  const envio = useMutation({
    mutationFn: enviarWebhook,
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['eventos'] })
      clienteDeConsultas.invalidateQueries({ queryKey: ['dlt'] })
      clienteDeConsultas.invalidateQueries({ queryKey: ['estoque'] })
    },
  })

  function definirExemplo(eventoDoExemplo: string) {
    const corpo = gerarExemplo(eventoDoExemplo)
    setEvento(eventoDoExemplo)
    setBody(corpo)
    setBodyGerado(corpo)
  }

  function trocarEvento(novo: string) {
    setEvento(novo)
    if (body === bodyGerado) {
      const corpo = gerarExemplo(novo)
      setBody(corpo)
      setBodyGerado(corpo)
    }
  }

  function formatar() {
    if (!situacao.valido) return
    const formatado = JSON.stringify(JSON.parse(body), null, 2)
    setBody(formatado)
    setBodyGerado(formatado)
  }

  function submeter(e: FormEvent) {
    e.preventDefault()
    envio.mutate({ empresa, erp, evento: eventoAtual, body })
  }

  const requisito = preRequisito(eventoAtual)

  return (
    <form onSubmit={submeter} className={`${cartao} space-y-4`}>
      <div>
        <h3 className="font-medium">Um evento</h3>
        <p className="text-sm text-slate-500">
          Escolha o evento e envie um body. O exemplo de sucesso acompanha o evento selecionado.
        </p>
      </div>

      <div className="flex flex-wrap items-end justify-between gap-3">
        <label className="text-sm">
          <span className="mb-1 block font-medium">Evento</span>
          <select
            aria-label="Evento"
            value={eventoAtual}
            onChange={(e) => trocarEvento(e.target.value)}
            className={`${campo} min-w-[11rem]`}
          >
            {opcoesEvento.map((codigo) => (
              <option key={codigo} value={codigo}>
                {codigo}
              </option>
            ))}
          </select>
        </label>

        <div className="flex flex-wrap gap-2">
          <button type="button" onClick={() => definirExemplo(eventoAtual)} className={botao}>
            Body de sucesso
          </button>
          {EXEMPLOS_BODY.map((exemplo) => (
            <button
              key={exemplo.evento}
              type="button"
              onClick={() => definirExemplo(exemplo.evento)}
              className={botao}
            >
              {exemplo.rotulo}
            </button>
          ))}
          <button
            type="button"
            onClick={() => {
              const corpo = gerarFalha()
              setBody(corpo)
              setBodyGerado(corpo)
            }}
            className={botao}
          >
            Body de falha
          </button>
        </div>
      </div>

      {requisito && <p className="text-xs text-slate-500">ⓘ {requisito}</p>}

      <label className="block text-sm">
        <span className="mb-1 flex flex-wrap items-center justify-between gap-2 font-medium">
          <span>Body</span>
          <span
            className={`rounded-full px-2 py-0.5 text-xs font-medium ${
              situacao.valido
                ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200'
                : 'bg-amber-100 text-amber-800 dark:bg-amber-900 dark:text-amber-200'
            }`}
          >
            {situacao.valido ? 'JSON válido' : 'JSON inválido'}
          </span>
        </span>
        <textarea
          aria-label="Body"
          value={body}
          onChange={(e) => setBody(e.target.value)}
          rows={10}
          spellCheck={false}
          className={`${campo} w-full font-mono text-xs`}
        />
        {!situacao.valido && (
          <span className="mt-1 block text-xs text-amber-600">{situacao.erro}</span>
        )}
        <span className="mt-1 block text-xs text-slate-500">
          O body vai como texto: o HMAC cobre os bytes exatos. O consumidor simula falha quando
          contém a substring <code>"falhar":true</code> (sem espaço).
        </span>
      </label>

      <div className="flex flex-wrap items-center gap-3">
        <button type="submit" disabled={envio.isPending || !destinoPronto} className={primario}>
          {envio.isPending ? 'Enviando…' : 'Assinar e enviar'}
        </button>
        <button type="button" onClick={formatar} disabled={!situacao.valido} className={botao}>
          Formatar JSON
        </button>
        <span className="text-xs text-slate-500">
          {destinoPronto
            ? `${empresa} / ${erp} / ${eventoAtual}`
            : 'sem integração selecionada (cadastre em Integrações)'}
        </span>
      </div>

      {envio.isSuccess && (
        <p className="rounded-md bg-emerald-50 px-3 py-2 text-sm text-emerald-800 dark:bg-emerald-950 dark:text-emerald-200">
          202 - evento aceito no Kafka (a API assinou com o segredo da integração). O
          processamento aparece em Eventos recebidos como status 3, 4 ou 5.
        </p>
      )}
      {envio.isError && (
        <p
          role="alert"
          className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300"
        >
          {mensagemDeErro(envio.error)}
        </p>
      )}
    </form>
  )
}
