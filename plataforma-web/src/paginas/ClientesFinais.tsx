import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { listarEmpresas } from '../api/cadastros'
import {
  atualizarClienteFinal,
  criarClienteFinal,
  listarClientesFinais,
  STATUS_CLIENTE,
} from '../api/clientes'
import { mensagemDeErro } from '../api/cliente'

const VAZIO = { empresaId: 0, documento: '', nome: '', clienteExternoId: '', status: 'PROVISORIO' }

const CORES_STATUS: Record<string, string> = {
  ATIVO: 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200',
  PROVISORIO: 'bg-amber-100 text-amber-800 dark:bg-amber-900 dark:text-amber-200',
  INATIVO: 'bg-slate-200 text-slate-700 dark:bg-slate-800 dark:text-slate-300',
}

export function ClientesFinais() {
  const clienteDeConsultas = useQueryClient()
  const [empresaId, setEmpresaId] = useState<number | undefined>()
  const [rascunho, setRascunho] = useState(VAZIO)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const empresas = useQuery({ queryKey: ['cadastros', 'empresas'], queryFn: listarEmpresas })
  const lista = useQuery({
    queryKey: ['clientes-finais', empresaId],
    queryFn: () => listarClientesFinais(empresaId),
  })

  const salvar = useMutation({
    mutationFn: (dados: typeof VAZIO) =>
      editandoId !== null
        ? atualizarClienteFinal(editandoId, { nome: dados.nome, status: dados.status })
        : criarClienteFinal({
            empresaId: dados.empresaId,
            documento: dados.documento,
            nome: dados.nome,
            clienteExternoId: dados.clienteExternoId || undefined,
          }),
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['clientes-finais'] })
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
        <h2 className="text-2xl font-semibold">Clientes finais</h2>
        <p className="mt-1 text-sm text-slate-500">
          Cadastro por empresa. O documento é validado por dígito e normalizado para só números.
          Escrita só ADMIN.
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
        {lista.data?.length === 0 && <p className="p-6 text-sm text-slate-500">Nenhum cliente final.</p>}
        {lista.data && lista.data.length > 0 && (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
              <tr>
                <th className="px-3 py-2">#</th>
                <th className="px-3 py-2">Empresa</th>
                <th className="px-3 py-2">Documento</th>
                <th className="px-3 py-2">Nome</th>
                <th className="px-3 py-2">Status</th>
                <th className="px-3 py-2">ID externo</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {lista.data.map((cliente) => (
                <tr key={cliente.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                  <td className="px-3 py-2 font-mono text-xs">{cliente.id}</td>
                  <td className="px-3 py-2">{cliente.empresa}</td>
                  <td className="px-3 py-2 font-mono text-xs">{cliente.documento}</td>
                  <td className="px-3 py-2">{cliente.nome}</td>
                  <td className="px-3 py-2">
                    <span
                      className={`inline-block rounded-full px-2 py-0.5 text-xs font-medium ${
                        CORES_STATUS[cliente.status] ?? 'bg-slate-200 text-slate-700'
                      }`}
                    >
                      {cliente.status}
                    </span>
                  </td>
                  <td className="px-3 py-2 font-mono text-xs">{cliente.clienteExternoId ?? '—'}</td>
                  <td className="px-3 py-2 text-right">
                    <button
                      type="button"
                      onClick={() => {
                        setEditandoId(cliente.id)
                        setRascunho({
                          empresaId: cliente.empresaId,
                          documento: cliente.documento,
                          nome: cliente.nome,
                          clienteExternoId: cliente.clienteExternoId ?? '',
                          status: cliente.status,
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
            aria-label="Empresa do cliente"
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
          <span className="mb-1 block font-medium">Documento (CPF/CNPJ)</span>
          <input
            value={rascunho.documento}
            disabled={editandoId !== null}
            onChange={(e) => setRascunho({ ...rascunho, documento: e.target.value })}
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
          <span className="mb-1 block font-medium">ID externo</span>
          <input
            value={rascunho.clienteExternoId}
            disabled={editandoId !== null}
            onChange={(e) => setRascunho({ ...rascunho, clienteExternoId: e.target.value })}
            className={campo}
          />
        </label>
        {editandoId !== null && (
          <label className="text-sm">
            <span className="mb-1 block font-medium">Status</span>
            <select
              aria-label="Status do cliente"
              value={rascunho.status}
              onChange={(e) => setRascunho({ ...rascunho, status: e.target.value })}
              className={campo}
            >
              {STATUS_CLIENTE.map((status) => (
                <option key={status} value={status}>
                  {status}
                </option>
              ))}
            </select>
          </label>
        )}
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
