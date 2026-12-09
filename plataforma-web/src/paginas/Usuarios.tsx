import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { mensagemDeErro } from '../api/cliente'
import {
  atualizarUsuario,
  criarUsuario,
  listarUsuarios,
  PERFIS,
  type AtualizacaoUsuario,
  type PedidoUsuario,
} from '../api/usuarios'

const VAZIO = { nome: '', senha: '', perfis: ['OPERADOR'] as string[], ativo: true }

export function Usuarios() {
  const clienteDeConsultas = useQueryClient()
  const lista = useQuery({ queryKey: ['usuarios'], queryFn: listarUsuarios })
  const [rascunho, setRascunho] = useState(VAZIO)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const salvar = useMutation({
    mutationFn: (dados: typeof VAZIO) => {
      if (editandoId !== null) {
        // Senha vazia no modo edição = não troca (campo nulo).
        const atualizacao: AtualizacaoUsuario = {
          perfis: dados.perfis,
          ativo: dados.ativo,
          senha: dados.senha || undefined,
        }
        return atualizarUsuario(editandoId, atualizacao)
      }
      const pedido: PedidoUsuario = {
        nome: dados.nome,
        senha: dados.senha,
        perfis: dados.perfis,
        ativo: dados.ativo,
      }
      return criarUsuario(pedido)
    },
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['usuarios'] })
      setRascunho(VAZIO)
      setEditandoId(null)
    },
  })

  function submeter(e: FormEvent) {
    e.preventDefault()
    salvar.mutate(rascunho)
  }

  function alternarPerfil(perfil: string) {
    setRascunho({
      ...rascunho,
      perfis: rascunho.perfis.includes(perfil)
        ? rascunho.perfis.filter((p) => p !== perfil)
        : [...rascunho.perfis, perfil],
    })
  }

  const campo =
    'rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700'
  const botao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Usuários</h2>
        <p className="mt-1 text-sm text-slate-500">
          Usuários do console com perfis ADMIN/OPERADOR. A senha vira hash BCrypt no servidor e
          nunca volta pela API. Só ADMIN.
        </p>
      </div>

      {lista.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(lista.error)}
        </p>
      )}

      <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        {lista.data?.length === 0 && <p className="p-6 text-sm text-slate-500">Nenhum usuário.</p>}
        {lista.data && lista.data.length > 0 && (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
              <tr>
                <th className="px-3 py-2">#</th>
                <th className="px-3 py-2">Nome</th>
                <th className="px-3 py-2">Perfis</th>
                <th className="px-3 py-2">Ativo</th>
                <th className="px-3 py-2">Atualizado em</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {lista.data.map((usuario) => (
                <tr key={usuario.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                  <td className="px-3 py-2 font-mono text-xs">{usuario.id}</td>
                  <td className="px-3 py-2">{usuario.nome}</td>
                  <td className="px-3 py-2">{usuario.perfis.join(', ')}</td>
                  <td className="px-3 py-2">{usuario.ativo ? 'sim' : 'não'}</td>
                  <td className="px-3 py-2 text-xs text-slate-500">
                    {new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' }).format(
                      new Date(usuario.atualizadoEm),
                    )}
                  </td>
                  <td className="px-3 py-2 text-right">
                    <button
                      type="button"
                      onClick={() => {
                        setEditandoId(usuario.id)
                        setRascunho({
                          nome: usuario.nome,
                          senha: '',
                          perfis: usuario.perfis,
                          ativo: usuario.ativo,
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
          <span className="mb-1 block font-medium">Nome</span>
          <input
            value={rascunho.nome}
            disabled={editandoId !== null}
            onChange={(e) => setRascunho({ ...rascunho, nome: e.target.value })}
            className={campo}
          />
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">
            {editandoId !== null ? 'Nova senha (vazio = não troca)' : 'Senha (mín. 8)'}
          </span>
          <input
            type="password"
            value={rascunho.senha}
            onChange={(e) => setRascunho({ ...rascunho, senha: e.target.value })}
            className={campo}
          />
        </label>
        <fieldset className="text-sm">
          <legend className="mb-1 font-medium">Perfis</legend>
          <div className="flex gap-3">
            {PERFIS.map((perfil) => (
              <label key={perfil} className="flex items-center gap-1">
                <input
                  type="checkbox"
                  checked={rascunho.perfis.includes(perfil)}
                  onChange={() => alternarPerfil(perfil)}
                />
                {perfil}
              </label>
            ))}
          </div>
        </fieldset>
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
