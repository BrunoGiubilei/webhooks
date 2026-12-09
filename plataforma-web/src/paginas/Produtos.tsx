import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { listarEmpresas } from '../api/cadastros'
import { mensagemDeErro } from '../api/cliente'
import {
  atualizarProduto,
  criarProduto,
  listarProdutos,
  type AtualizacaoProduto,
  type PedidoProduto,
} from '../api/produtos'

const VAZIO = { empresaId: 0, sku: '', codbarras: '', nome: '', unidade: 'UN', ativo: true }

export function Produtos() {
  const clienteDeConsultas = useQueryClient()
  const [empresaId, setEmpresaId] = useState<number | undefined>()
  const [rascunho, setRascunho] = useState(VAZIO)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const empresas = useQuery({ queryKey: ['cadastros', 'empresas'], queryFn: listarEmpresas })
  const lista = useQuery({
    queryKey: ['produtos', 'lista', empresaId],
    queryFn: () => listarProdutos(empresaId),
  })

  const salvar = useMutation({
    mutationFn: (dados: typeof VAZIO) => {
      if (editandoId !== null) {
        const atualizacao: AtualizacaoProduto = {
          codbarras: dados.codbarras,
          nome: dados.nome,
          unidade: dados.unidade,
          ativo: dados.ativo,
        }
        return atualizarProduto(editandoId, atualizacao)
      }
      const pedido: PedidoProduto = {
        empresaId: dados.empresaId,
        sku: dados.sku,
        codbarras: dados.codbarras || undefined,
        nome: dados.nome,
        unidade: dados.unidade,
        ativo: dados.ativo,
      }
      return criarProduto(pedido)
    },
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['produtos'] })
      setRascunho(VAZIO)
      setEditandoId(null)
    },
  })

  function submeter(e: FormEvent) {
    e.preventDefault()
    salvar.mutate(rascunho)
  }

  const campo =
    'rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700'
  const botao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Produtos</h2>
        <p className="mt-1 text-sm text-slate-500">
          O par empresa + SKU identifica o produto nos eventos ESTOQUE. Escrita só ADMIN.
        </p>
      </div>

      <label className="block text-sm">
        <span className="mb-1 block font-medium">Empresa</span>
        <select
          aria-label="Empresa"
          value={empresaId ?? ''}
          onChange={(e) => setEmpresaId(e.target.value ? Number(e.target.value) : undefined)}
          className={campo}
        >
          <option value="">todas</option>
          {empresas.data?.map((empresa) => (
            <option key={empresa.id} value={empresa.id}>
              {empresa.nome}
            </option>
          ))}
        </select>
      </label>

      {lista.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(lista.error)}
        </p>
      )}

      <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        {lista.data?.length === 0 && <p className="p-6 text-sm text-slate-500">Nenhum produto.</p>}
        {lista.data && lista.data.length > 0 && (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
              <tr>
                <th className="px-3 py-2">#</th>
                <th className="px-3 py-2">Empresa</th>
                <th className="px-3 py-2">SKU</th>
                <th className="px-3 py-2">Nome</th>
                <th className="px-3 py-2">Un.</th>
                <th className="px-3 py-2">Cód. barras</th>
                <th className="px-3 py-2">Ativo</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {lista.data.map((produto) => (
                <tr key={produto.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                  <td className="px-3 py-2 font-mono text-xs">{produto.id}</td>
                  <td className="px-3 py-2">{produto.empresa}</td>
                  <td className="px-3 py-2 font-mono text-xs">{produto.sku}</td>
                  <td className="px-3 py-2">{produto.nome}</td>
                  <td className="px-3 py-2">{produto.unidade}</td>
                  <td className="px-3 py-2 font-mono text-xs">{produto.codbarras ?? '—'}</td>
                  <td className="px-3 py-2">{produto.ativo ? 'sim' : 'não'}</td>
                  <td className="px-3 py-2 text-right">
                    <button
                      type="button"
                      onClick={() => {
                        setEditandoId(produto.id)
                        setRascunho({
                          empresaId: produto.empresaId,
                          sku: produto.sku,
                          codbarras: produto.codbarras ?? '',
                          nome: produto.nome,
                          unidade: produto.unidade,
                          ativo: produto.ativo,
                        })
                      }}
                      className={botao}
                    >
                      Editar
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <form
        onSubmit={submeter}
        className="flex flex-wrap items-end gap-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900"
      >
        <label className="text-sm">
          <span className="mb-1 block font-medium">Empresa</span>
          <select
            aria-label="Empresa do produto"
            value={rascunho.empresaId || ''}
            disabled={editandoId !== null}
            onChange={(e) => setRascunho({ ...rascunho, empresaId: Number(e.target.value) })}
            className={campo}
          >
            <option value="">escolha…</option>
            {empresas.data?.map((empresa) => (
              <option key={empresa.id} value={empresa.id}>
                {empresa.nome}
              </option>
            ))}
          </select>
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">SKU</span>
          <input
            value={rascunho.sku}
            disabled={editandoId !== null}
            onChange={(e) => setRascunho({ ...rascunho, sku: e.target.value })}
            className={campo}
          />
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">Nome</span>
          <input
            value={rascunho.nome}
            onChange={(e) => setRascunho({ ...rascunho, nome: e.target.value })}
            className={campo}
          />
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">Unidade</span>
          <input
            value={rascunho.unidade}
            onChange={(e) => setRascunho({ ...rascunho, unidade: e.target.value })}
            className={`${campo} w-16`}
          />
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">Cód. barras</span>
          <input
            value={rascunho.codbarras}
            onChange={(e) => setRascunho({ ...rascunho, codbarras: e.target.value })}
            className={campo}
          />
        </label>
        <label className="flex items-end gap-2 pb-1.5 text-sm">
          <input
            type="checkbox"
            checked={rascunho.ativo}
            onChange={(e) => setRascunho({ ...rascunho, ativo: e.target.checked })}
          />
          ativo
        </label>
        <div className="flex items-end gap-2">
          <button
            type="submit"
            disabled={salvar.isPending}
            className="rounded-md bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-60"
          >
            {salvar.isPending ? 'Salvando…' : editandoId !== null ? 'Salvar edição' : 'Criar'}
          </button>
          {editandoId !== null && (
            <button
              type="button"
              onClick={() => {
                setEditandoId(null)
                setRascunho(VAZIO)
              }}
              className={botao}
            >
              Cancelar
            </button>
          )}
        </div>
      </form>

      {salvar.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(salvar.error)}
        </p>
      )}
    </section>
  )
}
