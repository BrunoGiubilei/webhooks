import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { mensagemDeErro } from '../../api/cliente'
import {
  consultarSimulacao,
  iniciarSimulacao,
  pararSimulacao,
  type PedidoSimulacao,
} from '../../api/simulacao'
import { botao, campo, cartao, primario } from './estilos'

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'medium' })

const SIMULACAO_INICIAL: PedidoSimulacao = {
  taxa: 10,
  duracaoSegundos: 60,
  empresas: 3,
  percentualFalha: 2,
  percentualDuplicado: 13,
  semFalhas: false,
}

export function SimulacaoCarga() {
  const clienteDeConsultas = useQueryClient()

  const simulacao = useQuery({
    queryKey: ['simulacao'],
    queryFn: consultarSimulacao,
    // Mesmo papel do @st.fragment(run_every=2) do Streamlit: repete a consulta.
    refetchInterval: 2000,
  })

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

  function campoNumero(
    rotulo: string,
    chave: keyof Omit<PedidoSimulacao, 'semFalhas'>,
    min: number,
    max: number,
  ) {
    return (
      <label className="text-sm">
        <span className="mb-1 block font-medium">{rotulo}</span>
        <input
          type="number"
          min={min}
          max={max}
          value={pedido[chave]}
          onChange={(e) => setPedido({ ...pedido, [chave]: Number(e.target.value) })}
          className={`${campo} w-full`}
        />
      </label>
    )
  }

  return (
    <div className={`${cartao} space-y-4`}>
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
          className={primario}
        >
          Iniciar simulação
        </button>
        <button
          type="button"
          disabled={parar.isPending || !rodando}
          onClick={() => parar.mutate()}
          className={botao}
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
        <p
          role="alert"
          className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300"
        >
          {mensagemDeErro(iniciar.error ?? parar.error)}
        </p>
      )}

      <div className="rounded-md border border-slate-200 p-3 dark:border-slate-800">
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
            {estado.parametros.empresas} empresas · falha {estado.parametros.percentualFalha}% ·
            duplicado {estado.parametros.percentualDuplicado}%
            {estado.parametros.semFalhas ? ' · sem falhas' : ''}
          </p>
        )}

        {simulacao.isError && (
          <p
            role="alert"
            className="mt-3 rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300"
          >
            {mensagemDeErro(simulacao.error)}
          </p>
        )}
      </div>
    </div>
  )
}
