import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { listarEventosCatalogo } from '../api/cadastros'
import { mensagemDeErro } from '../api/cliente'
import { enviarWebhook } from '../api/envio'
import { buscarOpcoes } from '../api/eventos'
import {
  consultarSimulacao,
  iniciarSimulacao,
  pararSimulacao,
  type PedidoSimulacao,
} from '../api/simulacao'

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'medium' })

// Exemplos de body iguais aos do console Streamlit. O body vai como texto:
// o HMAC cobre os bytes exatos que o consumidor vai receber.
const corpoPadrao = () =>
  JSON.stringify({ pedido: crypto.randomUUID(), data: new Date().toISOString() }, null, 2)

// JSON.stringify ja gera separador sem espaco: o consumidor procura a substring exata "falhar":true.
const corpoFalha = () => JSON.stringify({ falhar: true, id: crypto.randomUUID() })

const corpoEstoque = () =>
  JSON.stringify(
    { sku: 'QM-500', deposito: '01', tipo: 'ENTRADA', quantidade: 12, motivo: 'COMPRA', documento: 'NF-1234' },
    null,
    2,
  )

const corpoProdutos = () =>
  JSON.stringify(
    { sku: 'QM-500', codbarras: '7891234567890', nome: 'Queijo Minas 500g', unidade: 'UN', ativo: true },
    null,
    2,
  )

const corpoNotaFiscal = () =>
  JSON.stringify(
    { numero: 'NF-1234', deposito: '01', itens: [{ sku: 'QM-500', quantidade: 10 }, { sku: 'QM-500', quantidade: 2 }] },
    null,
    2,
  )

const corpoVendas = () =>
  JSON.stringify(
    {
      numero: `P-${crypto.randomUUID().slice(0, 8)}`,
      cliente: 'Cliente de estudo',
      clienteDocumento: '529.982.247-25',
      deposito: '01',
      itens: [{ sku: 'QM-500', quantidade: 2 }],
    },
    null,
    2,
  )

const EXEMPLOS = [
  { rotulo: 'Body de sucesso', gerar: corpoPadrao },
  { rotulo: 'Body de falha ("falhar":true)', gerar: corpoFalha },
  { rotulo: 'Body de estoque', gerar: corpoEstoque },
  { rotulo: 'Body de produtos', gerar: corpoProdutos },
  { rotulo: 'Body de nota fiscal', gerar: corpoNotaFiscal },
  { rotulo: 'Body de vendas', gerar: corpoVendas },
]

const SIMULACAO_INICIAL: PedidoSimulacao = {
  taxa: 10,
  duracaoSegundos: 60,
  empresas: 3,
  percentualFalha: 2,
  percentualDuplicado: 13,
  semFalhas: false,
}

export function Eventos() {
  const clienteDeConsultas = useQueryClient()

  const opcoes = useQuery({ queryKey: ['eventos', 'opcoes'], queryFn: buscarOpcoes })
  const catalogo = useQuery({ queryKey: ['cadastros', 'eventos'], queryFn: listarEventosCatalogo })
  const simulacao = useQuery({
    queryKey: ['simulacao'],
    queryFn: consultarSimulacao,
    // Mesmo papel do @st.fragment(run_every=2) do Streamlit: repete a consulta.
    refetchInterval: 2000,
  })

  // ---------------------------------------------------------------- envio
  const [empresa, setEmpresa] = useState('')
  const [erp, setErp] = useState('')
  const [evento, setEvento] = useState('VENDAS')
  const [body, setBody] = useState(corpoPadrao)

  const integracoes = opcoes.data?.integracoes ?? []
  const empresas = [...new Set(integracoes.map((i) => i.empresa))].sort()
  // Valores derivados: se a lista muda, o selecionado cai para um existente (sem useEffect).
  const empresaAtual = empresas.includes(empresa) ? empresa : (empresas[0] ?? '')
  const erps = integracoes.filter((i) => i.empresa === empresaAtual).map((i) => i.erp).sort()
  const erpAtual = erps.includes(erp) ? erp : (erps[0] ?? '')
  const eventosAtivos = catalogo.data?.filter((e) => e.ativo) ?? []
  const eventoAtual = eventosAtivos.some((e) => e.codigo === evento)
    ? evento
    : (eventosAtivos.find((e) => e.codigo === 'VENDAS')?.codigo ?? eventosAtivos[0]?.codigo ?? 'VENDAS')

  const envio = useMutation({
    mutationFn: enviarWebhook,
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['eventos'] })
      clienteDeConsultas.invalidateQueries({ queryKey: ['dlt'] })
      clienteDeConsultas.invalidateQueries({ queryKey: ['estoque'] })
    },
  })

  function submeterEnvio(e: FormEvent) {
    e.preventDefault()
    envio.mutate({ empresa: empresaAtual, erp: erpAtual, evento: eventoAtual, body })
  }

  // ------------------------------------------------------------ simulacao
  const [pedido, setPedido] = useState<PedidoSimulacao>(SIMULACAO_INICIAL)
  const iniciar = useMutation({
    mutationFn: iniciarSimulacao,
    onSuccess: () => clienteDeConsultas.invalidateQueries({ queryKey: ['simulacao'] }),
  })
  const parar = useMutation({
    mutationFn: pararSimulacao,
    onSuccess: () => clienteDeConsultas.invalidateQueries({ queryKey: ['simulacao'] }),
  })

  const estado = simulacao.data
  const rodando = estado?.rodando ?? false

  const classeCampo =
    'w-full rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700'
  const classeBotao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'
  const classePrimario =
    'rounded-md bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-60'

  function campoNumero(rotulo: string, chave: keyof Omit<PedidoSimulacao, 'semFalhas'>, min: number, max: number) {
    return (
      <label className="text-sm">
        <span className="mb-1 block font-medium">{rotulo}</span>
        <input
          type="number"
          min={min}
          max={max}
          value={pedido[chave]}
          onChange={(e) => setPedido({ ...pedido, [chave]: Number(e.target.value) })}
          className={classeCampo}
        />
      </label>
    )
  }

  return (
    <section className="space-y-8">
      <div>
        <h2 className="text-2xl font-semibold">Gerar eventos</h2>
        <p className="mt-1 text-sm text-slate-500">
          O envio vai para a API do console, que resolve o segredo da integração, assina com
          HMAC-SHA256 e publica no Kafka. O console nunca vê o segredo.
        </p>
      </div>

      <form
        onSubmit={submeterEnvio}
        className="space-y-4 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900"
      >
        <h3 className="font-medium">Um webhook</h3>

        <div className="grid gap-3 sm:grid-cols-3">
          {empresas.length > 0 ? (
            <>
              <label className="text-sm">
                <span className="mb-1 block font-medium">Empresa</span>
                <select
                  aria-label="Empresa"
                  value={empresaAtual}
                  onChange={(e) => setEmpresa(e.target.value)}
                  className={classeCampo}
                >
                  {empresas.map((nome) => (
                    <option key={nome} value={nome}>
                      {nome}
                    </option>
                  ))}
                </select>
              </label>
              <label className="text-sm">
                <span className="mb-1 block font-medium">ERP</span>
                <select
                  aria-label="ERP"
                  value={erpAtual}
                  onChange={(e) => setErp(e.target.value)}
                  className={classeCampo}
                >
                  {erps.map((codigo) => (
                    <option key={codigo} value={codigo}>
                      {codigo}
                    </option>
                  ))}
                </select>
              </label>
            </>
          ) : (
            <>
              <label className="text-sm">
                <span className="mb-1 block font-medium">Empresa (livre)</span>
                <input value={empresa} onChange={(e) => setEmpresa(e.target.value)} className={classeCampo} />
              </label>
              <label className="text-sm">
                <span className="mb-1 block font-medium">ERP (livre)</span>
                <input value={erp} onChange={(e) => setErp(e.target.value)} className={classeCampo} />
              </label>
            </>
          )}

          <label className="text-sm">
            <span className="mb-1 block font-medium">Evento</span>
            <select
              aria-label="Evento"
              value={eventoAtual}
              onChange={(e) => setEvento(e.target.value)}
              className={classeCampo}
            >
              {(eventosAtivos.length > 0 ? eventosAtivos.map((e) => e.codigo) : ['VENDAS']).map((codigo) => (
                <option key={codigo} value={codigo}>
                  {codigo}
                </option>
              ))}
            </select>
          </label>
        </div>

        <div className="flex flex-wrap gap-2">
          {EXEMPLOS.map((exemplo) => (
            <button key={exemplo.rotulo} type="button" onClick={() => setBody(exemplo.gerar())} className={classeBotao}>
              {exemplo.rotulo}
            </button>
          ))}
        </div>

        <label className="block text-sm">
          <span className="mb-1 block font-medium">Body</span>
          <textarea
            aria-label="Body"
            value={body}
            onChange={(e) => setBody(e.target.value)}
            rows={8}
            className={`${classeCampo} font-mono text-xs`}
          />
          <span className="mt-1 block text-xs text-slate-500">
            O consumidor simula falha quando o body contém a substring exata <code>"falhar":true</code> (sem espaço).
          </span>
        </label>

        <div className="flex items-center gap-3">
          <button type="submit" disabled={envio.isPending} className={classePrimario}>
            {envio.isPending ? 'Enviando…' : 'Assinar e enviar'}
          </button>
          <span className="text-xs text-slate-500">
            {empresaAtual && erpAtual ? `${empresaAtual} / ${erpAtual} / ${eventoAtual}` : 'sem integração selecionada'}
          </span>
        </div>

        {envio.isSuccess && (
          <p className="rounded-md bg-emerald-50 px-3 py-2 text-sm text-emerald-800 dark:bg-emerald-950 dark:text-emerald-200">
            202 - evento aceito no Kafka (a API assinou com o segredo da integração).
          </p>
        )}
        {envio.isError && (
          <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
            {mensagemDeErro(envio.error)}
          </p>
        )}
      </form>

      <div className="space-y-4 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
        <div>
          <h3 className="font-medium">Simulação de carga</h3>
          <p className="text-sm text-slate-500">
            A API agenda no servidor a geração de eventos, publicando pelo mesmo caminho do receptor.
            Fechar a aba não para a simulação.
          </p>
        </div>

        <div className="grid gap-3 sm:grid-cols-3">
          {campoNumero('Requisições/s', 'taxa', 1, 200)}
          {campoNumero('Duração (s, 0 = até parar)', 'duracaoSegundos', 0, 3600)}
          {campoNumero('Empresas', 'empresas', 1, 20)}
          {campoNumero('% falha', 'percentualFalha', 0, 100)}
          {campoNumero('% duplicado', 'percentualDuplicado', 0, 100)}
          <label className="flex items-end gap-2 pb-1.5 text-sm">
            <input
              type="checkbox"
              checked={pedido.semFalhas}
              onChange={(e) => setPedido({ ...pedido, semFalhas: e.target.checked })}
            />
            Sem eventos que falham
          </label>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            disabled={iniciar.isPending || rodando}
            onClick={() => iniciar.mutate(pedido)}
            className={classePrimario}
          >
            Iniciar simulação
          </button>
          <button
            type="button"
            disabled={parar.isPending || !rodando}
            onClick={() => parar.mutate()}
            className={classeBotao}
          >
            Parar simulação
          </button>
          {estado && (
            <span className="self-center text-xs text-slate-500">
              {estado.enviados} enviados · {estado.aceitos} aceitos · {estado.erros} erros
            </span>
          )}
        </div>

        {(iniciar.isError || parar.isError) && (
          <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
            {mensagemDeErro(iniciar.error ?? parar.error)}
          </p>
        )}
      </div>

      <div className="rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
        <div className="flex flex-wrap items-center gap-3">
          <span
            className={`inline-block rounded-full px-2.5 py-0.5 text-xs font-medium ${
              rodando
                ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200'
                : 'bg-slate-200 text-slate-700 dark:bg-slate-800 dark:text-slate-300'
            }`}
          >
            {rodando ? 'rodando' : 'parada'}
          </span>
          <span className="text-xs text-slate-500">
            atualiza a cada 2 s
            {estado?.inicio ? ` · desde ${formatadorData.format(new Date(estado.inicio))}` : ''}
          </span>
        </div>

        <dl className="mt-4 grid grid-cols-3 gap-3 sm:max-w-md">
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">enviados</dt>
            <dd className="text-xl font-semibold tabular-nums">{estado?.enviados ?? 0}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">aceitos</dt>
            <dd className="text-xl font-semibold tabular-nums">{estado?.aceitos ?? 0}</dd>
          </div>
          <div className="rounded-md bg-slate-100 p-3 dark:bg-slate-950">
            <dt className="text-xs text-slate-500">erros</dt>
            <dd className="text-xl font-semibold tabular-nums">{estado?.erros ?? 0}</dd>
          </div>
        </dl>

        {estado?.parametros && (
          <p className="mt-3 text-xs text-slate-500">
            última simulação: {estado.parametros.taxa}/s por {estado.parametros.duracaoSegundos}s ·{' '}
            {estado.parametros.empresas} empresas · falha {estado.parametros.percentualFalha}% · duplicado{' '}
            {estado.parametros.percentualDuplicado}%
            {estado.parametros.semFalhas ? ' · sem falhas' : ''}
          </p>
        )}

        {simulacao.isError && (
          <p role="alert" className="mt-3 rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
            {mensagemDeErro(simulacao.error)}
          </p>
        )}
      </div>
    </section>
  )
}
