import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { mensagemDeErro } from '../api/cliente'
import { listarDepositos, listarEmpresas } from '../api/cadastros'
import { consultarMovimentacoes, consultarSaldos } from '../api/estoque'
import { listarProdutos } from '../api/produtos'

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
const formatadorNumero = new Intl.NumberFormat('pt-BR')

type Aba = 'saldo' | 'movimentacoes'

export function Estoque() {
  const [aba, setAba] = useState<Aba>('saldo')
  const [empresaId, setEmpresaId] = useState<number | undefined>()
  const [depositoId, setDepositoId] = useState<number | undefined>()
  const [produtoId, setProdutoId] = useState<number | undefined>()
  const [limite, setLimite] = useState(100)

  const empresas = useQuery({ queryKey: ['cadastros', 'empresas'], queryFn: listarEmpresas })
  const depositos = useQuery({ queryKey: ['cadastros', 'depositos'], queryFn: listarDepositos })
  const produtos = useQuery({
    queryKey: ['produtos', 'filtro', empresaId],
    queryFn: () => listarProdutos(empresaId),
  })

  // enabled: só busca a aba visível. Trocar de aba não carrega as duas consultas.
  const saldos = useQuery({
    queryKey: ['estoque', 'saldos', empresaId, depositoId],
    queryFn: () => consultarSaldos(empresaId, depositoId),
    enabled: aba === 'saldo',
  })
  const movimentacoes = useQuery({
    queryKey: ['estoque', 'movimentacoes', empresaId, produtoId, limite],
    queryFn: () => consultarMovimentacoes({ empresaId, produtoId, limite }),
    enabled: aba === 'movimentacoes',
  })

  function trocarEmpresa(valor: string) {
    setEmpresaId(valor ? Number(valor) : undefined)
    // Depósito e produto pertencem a uma empresa: o filtro antigo deixaria de valer.
    setDepositoId(undefined)
    setProdutoId(undefined)
  }

  const classeCampo =
    'rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700'
  const classeAba = (ativa: boolean) =>
    `rounded-md px-3 py-1.5 text-sm ${
      ativa
        ? 'bg-indigo-600 font-medium text-white'
        : 'border border-slate-300 hover:bg-slate-100 dark:border-slate-700 dark:hover:bg-slate-800'
    }`

  const erro = aba === 'saldo' ? saldos.error : movimentacoes.error

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Estoque</h2>
        <p className="mt-1 text-sm text-slate-500">
          Saldo materializado por produto/depósito e o ledger que explica cada mudança.
        </p>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <button type="button" onClick={() => setAba('saldo')} className={classeAba(aba === 'saldo')}>
          Saldo
        </button>
        <button
          type="button"
          onClick={() => setAba('movimentacoes')}
          className={classeAba(aba === 'movimentacoes')}
        >
          Movimentações
        </button>

        <span className="mx-2 h-5 w-px bg-slate-300 dark:bg-slate-700" />

        <select
          aria-label="Empresa"
          value={empresaId ?? ''}
          onChange={(e) => trocarEmpresa(e.target.value)}
          className={classeCampo}
        >
          <option value="">todas as empresas</option>
          {empresas.data?.map((empresa) => (
            <option key={empresa.id} value={empresa.id}>
              {empresa.nome}
            </option>
          ))}
        </select>

        {aba === 'saldo' ? (
          <select
            aria-label="Depósito"
            value={depositoId ?? ''}
            onChange={(e) => setDepositoId(e.target.value ? Number(e.target.value) : undefined)}
            className={classeCampo}
          >
            <option value="">todos os depósitos</option>
            {depositos.data
              ?.filter((deposito) => !empresaId || deposito.empresaId === empresaId)
              .map((deposito) => (
                <option key={deposito.id} value={deposito.id}>
                  {deposito.empresa} · {deposito.codigo} - {deposito.nome}
                </option>
              ))}
          </select>
        ) : (
          <>
            <select
              aria-label="Produto"
              value={produtoId ?? ''}
              onChange={(e) => setProdutoId(e.target.value ? Number(e.target.value) : undefined)}
              className={classeCampo}
            >
              <option value="">todos os produtos</option>
              {produtos.data?.map((produto) => (
                <option key={produto.id} value={produto.id}>
                  {produto.sku} - {produto.nome}
                </option>
              ))}
            </select>
            <select
              aria-label="Limite de linhas"
              value={limite}
              onChange={(e) => setLimite(Number(e.target.value))}
              className={classeCampo}
            >
              {[50, 100, 200, 500].map((valor) => (
                <option key={valor} value={valor}>
                  {valor} linhas
                </option>
              ))}
            </select>
          </>
        )}
      </div>

      {erro && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(erro)}
        </p>
      )}

      {aba === 'saldo' && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
          {saldos.isLoading && <p className="p-6 text-sm text-slate-500">Carregando…</p>}
          {saldos.data?.length === 0 && <p className="p-6 text-sm text-slate-500">Nenhum saldo com esses filtros.</p>}
          {saldos.data && saldos.data.length > 0 && (
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                <tr>
                  <th className="px-3 py-2">Empresa</th>
                  <th className="px-3 py-2">Produto</th>
                  <th className="px-3 py-2">Depósito</th>
                  <th className="px-3 py-2 text-right">Quantidade</th>
                  <th className="px-3 py-2">Atualizado em</th>
                </tr>
              </thead>
              <tbody>
                {saldos.data.map((saldo) => (
                  <tr
                    key={`${saldo.produtoId}-${saldo.depositoId}`}
                    className="border-b border-slate-100 last:border-0 dark:border-slate-800"
                  >
                    <td className="px-3 py-2">{saldo.empresa}</td>
                    <td className="px-3 py-2">
                      <span className="font-mono text-xs">{saldo.sku}</span> {saldo.produto}
                    </td>
                    <td className="px-3 py-2">{saldo.deposito}</td>
                    <td
                      className={`px-3 py-2 text-right tabular-nums ${
                        saldo.quantidade < 0 ? 'font-semibold text-red-600 dark:text-red-400' : ''
                      }`}
                    >
                      {formatadorNumero.format(saldo.quantidade)}
                    </td>
                    <td className="px-3 py-2 text-xs text-slate-500">
                      {formatadorData.format(new Date(saldo.atualizadoEm))}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      {aba === 'movimentacoes' && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
          {movimentacoes.isLoading && <p className="p-6 text-sm text-slate-500">Carregando…</p>}
          {movimentacoes.data?.length === 0 && (
            <p className="p-6 text-sm text-slate-500">Nenhuma movimentação com esses filtros.</p>
          )}
          {movimentacoes.data && movimentacoes.data.length > 0 && (
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                <tr>
                  <th className="px-3 py-2">#</th>
                  <th className="px-3 py-2">Ocorrido em</th>
                  <th className="px-3 py-2">Tipo</th>
                  <th className="px-3 py-2">Documento</th>
                  <th className="px-3 py-2">Produto</th>
                  <th className="px-3 py-2">Depósito</th>
                  <th className="px-3 py-2 text-right">Qtd.</th>
                  <th className="px-3 py-2 text-right">Saldo</th>
                  <th className="px-3 py-2">Motivo</th>
                  <th className="px-3 py-2">Webhook</th>
                </tr>
              </thead>
              <tbody>
                {movimentacoes.data.map((m) => (
                  <tr key={m.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                    <td className="px-3 py-2 font-mono text-xs">{m.id}</td>
                    <td className="px-3 py-2 text-xs text-slate-500">
                      {formatadorData.format(new Date(m.ocorridoEm ?? m.criadoEm))}
                    </td>
                    <td className="px-3 py-2">{m.tipo}</td>
                    <td className="px-3 py-2 font-mono text-xs">{m.documento || '—'}</td>
                    <td className="px-3 py-2">
                      <span className="font-mono text-xs">{m.sku}</span> {m.produto}
                    </td>
                    <td className="px-3 py-2">{m.deposito}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatadorNumero.format(m.quantidade)}</td>
                    <td className="px-3 py-2 text-right tabular-nums">
                      {formatadorNumero.format(m.saldoAnterior)} →{' '}
                      <strong>{formatadorNumero.format(m.saldoNovo)}</strong>
                    </td>
                    <td className="px-3 py-2 text-xs">{m.motivo}</td>
                    <td className="px-3 py-2 font-mono text-xs">{m.webhookId}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </section>
  )
}
