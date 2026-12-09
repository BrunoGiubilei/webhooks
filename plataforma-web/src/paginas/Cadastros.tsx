import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import {
  atualizarDeposito,
  atualizarEmpresa,
  atualizarErp,
  atualizarEventoCatalogo,
  criarDeposito,
  criarEmpresa,
  criarErp,
  criarEventoCatalogo,
  listarDepositos,
  listarEmpresas,
  listarErps,
  listarEventosCatalogo,
  type PedidoEmpresa,
} from '../api/cadastros'
import { mensagemDeErro } from '../api/cliente'
import { useAutenticacao } from '../auth/contexto'

const CLASSE_CAMPO =
  'w-full rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700'
const CLASSE_BOTAO =
  'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'
const CLASSE_PRIMARIO =
  'rounded-md bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-60'

function Campo({ rotulo, valor, onChange }: { rotulo: string; valor: string; onChange: (v: string) => void }) {
  return (
    <label className="text-sm">
      <span className="mb-1 block font-medium">{rotulo}</span>
      <input value={valor} onChange={(e) => onChange(e.target.value)} className={CLASSE_CAMPO} />
    </label>
  )
}

function CampoAtivo({ valor, onChange }: { valor: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className="flex items-end gap-2 pb-1.5 text-sm">
      <input type="checkbox" checked={valor} onChange={(e) => onChange(e.target.checked)} />
      ativo
    </label>
  )
}

function AcoesForm({
  editando,
  salvando,
  onCancelar,
}: {
  editando: boolean
  salvando: boolean
  onCancelar: () => void
}) {
  return (
    <div className="flex items-end gap-2">
      <button type="submit" disabled={salvando} className={CLASSE_PRIMARIO}>
        {salvando ? 'Salvando…' : editando ? 'Salvar edição' : 'Criar'}
      </button>
      {editando && (
        <button type="button" onClick={onCancelar} className={CLASSE_BOTAO}>
          Cancelar
        </button>
      )}
    </div>
  )
}

function Erro({ erro }: { erro: unknown }) {
  if (!erro) return null
  return (
    <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
      {mensagemDeErro(erro)}
    </p>
  )
}

const EMPRESA_VAZIA = { nome: '', cnpj: '', permitirEstoqueNegativo: false, ativo: true }

function SecaoEmpresas({ podeEscrever }: { podeEscrever: boolean }) {
  const clienteDeConsultas = useQueryClient()
  const lista = useQuery({ queryKey: ['cadastros', 'empresas'], queryFn: listarEmpresas })
  const [rascunho, setRascunho] = useState(EMPRESA_VAZIA)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const salvar = useMutation({
    mutationFn: (dados: typeof EMPRESA_VAZIA) => {
      const pedido: PedidoEmpresa = {
        nome: dados.nome,
        cnpj: dados.cnpj || undefined,
        permitirEstoqueNegativo: dados.permitirEstoqueNegativo,
        ativo: dados.ativo,
      }
      return editandoId === null ? criarEmpresa(pedido) : atualizarEmpresa(editandoId, pedido)
    },
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['cadastros', 'empresas'] })
      setRascunho(EMPRESA_VAZIA)
      setEditandoId(null)
    },
  })

  function submeter(e: FormEvent) {
    e.preventDefault()
    salvar.mutate(rascunho)
  }

  return (
    <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <h3 className="font-medium">Empresas</h3>
      {lista.data?.length === 0 && <p className="text-sm text-slate-500">Nenhuma empresa.</p>}
      {lista.data && lista.data.length > 0 && (
        <table className="w-full text-left text-sm">
          <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
            <tr>
              <th className="px-2 py-1.5">#</th>
              <th className="px-2 py-1.5">Nome</th>
              <th className="px-2 py-1.5">CNPJ</th>
              <th className="px-2 py-1.5">Estoque negativo</th>
              <th className="px-2 py-1.5">Ativo</th>
              <th className="px-2 py-1.5" />
            </tr>
          </thead>
          <tbody>
            {lista.data.map((empresa) => (
              <tr key={empresa.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                <td className="px-2 py-1.5 font-mono text-xs">{empresa.id}</td>
                <td className="px-2 py-1.5">{empresa.nome}</td>
                <td className="px-2 py-1.5 font-mono text-xs">{empresa.cnpj ?? '—'}</td>
                <td className="px-2 py-1.5">{empresa.permitirEstoqueNegativo ? 'sim' : 'não'}</td>
                <td className="px-2 py-1.5">{empresa.ativo ? 'sim' : 'não'}</td>
                <td className="px-2 py-1.5 text-right">
                  <button
                    type="button"
                    disabled={!podeEscrever}
                    onClick={() => {
                      setEditandoId(empresa.id)
                      setRascunho({
                        nome: empresa.nome,
                        cnpj: empresa.cnpj ?? '',
                        permitirEstoqueNegativo: empresa.permitirEstoqueNegativo,
                        ativo: empresa.ativo,
                      })
                    }}
                    className={CLASSE_BOTAO}
                  >
                    Editar
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {podeEscrever && (
        <form onSubmit={submeter} className="flex flex-wrap items-end gap-3">
          <Campo rotulo="Nome" valor={rascunho.nome} onChange={(nome) => setRascunho({ ...rascunho, nome })} />
          <Campo rotulo="CNPJ" valor={rascunho.cnpj} onChange={(cnpj) => setRascunho({ ...rascunho, cnpj })} />
          <label className="flex items-end gap-2 pb-1.5 text-sm">
            <input
              type="checkbox"
              checked={rascunho.permitirEstoqueNegativo}
              onChange={(e) => setRascunho({ ...rascunho, permitirEstoqueNegativo: e.target.checked })}
            />
            permite estoque negativo
          </label>
          <CampoAtivo valor={rascunho.ativo} onChange={(ativo) => setRascunho({ ...rascunho, ativo })} />
          <AcoesForm
            editando={editandoId !== null}
            salvando={salvar.isPending}
            onCancelar={() => {
              setEditandoId(null)
              setRascunho(EMPRESA_VAZIA)
            }}
          />
        </form>
      )}
      <Erro erro={salvar.error} />
    </div>
  )
}

const ERP_VAZIO = { codigo: '', nome: '', ativo: true }

function SecaoErps({ podeEscrever }: { podeEscrever: boolean }) {
  const clienteDeConsultas = useQueryClient()
  const lista = useQuery({ queryKey: ['cadastros', 'erps'], queryFn: listarErps })
  const [rascunho, setRascunho] = useState(ERP_VAZIO)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const salvar = useMutation({
    mutationFn: (dados: typeof ERP_VAZIO) =>
      editandoId === null ? criarErp(dados) : atualizarErp(editandoId, dados),
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['cadastros', 'erps'] })
      setRascunho(ERP_VAZIO)
      setEditandoId(null)
    },
  })

  return (
    <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <h3 className="font-medium">ERPs</h3>
      {lista.data?.length === 0 && <p className="text-sm text-slate-500">Nenhum ERP.</p>}
      {lista.data && lista.data.length > 0 && (
        <table className="w-full text-left text-sm">
          <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
            <tr>
              <th className="px-2 py-1.5">#</th>
              <th className="px-2 py-1.5">Código</th>
              <th className="px-2 py-1.5">Nome</th>
              <th className="px-2 py-1.5">Ativo</th>
              <th className="px-2 py-1.5" />
            </tr>
          </thead>
          <tbody>
            {lista.data.map((erp) => (
              <tr key={erp.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                <td className="px-2 py-1.5 font-mono text-xs">{erp.id}</td>
                <td className="px-2 py-1.5">{erp.codigo}</td>
                <td className="px-2 py-1.5">{erp.nome}</td>
                <td className="px-2 py-1.5">{erp.ativo ? 'sim' : 'não'}</td>
                <td className="px-2 py-1.5 text-right">
                  <button
                    type="button"
                    disabled={!podeEscrever}
                    onClick={() => {
                      setEditandoId(erp.id)
                      setRascunho({ codigo: erp.codigo, nome: erp.nome, ativo: erp.ativo })
                    }}
                    className={CLASSE_BOTAO}
                  >
                    Editar
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {podeEscrever && (
        <form
          onSubmit={(e) => {
            e.preventDefault()
            salvar.mutate(rascunho)
          }}
          className="flex flex-wrap items-end gap-3"
        >
          <Campo rotulo="Código" valor={rascunho.codigo} onChange={(codigo) => setRascunho({ ...rascunho, codigo })} />
          <Campo rotulo="Nome" valor={rascunho.nome} onChange={(nome) => setRascunho({ ...rascunho, nome })} />
          <CampoAtivo valor={rascunho.ativo} onChange={(ativo) => setRascunho({ ...rascunho, ativo })} />
          <AcoesForm
            editando={editandoId !== null}
            salvando={salvar.isPending}
            onCancelar={() => {
              setEditandoId(null)
              setRascunho(ERP_VAZIO)
            }}
          />
        </form>
      )}
      <Erro erro={salvar.error} />
    </div>
  )
}

const EVENTO_VAZIO = { codigo: '', nome: '', descricao: '', ativo: true }

function SecaoEventos({ podeEscrever }: { podeEscrever: boolean }) {
  const clienteDeConsultas = useQueryClient()
  const lista = useQuery({ queryKey: ['cadastros', 'eventos'], queryFn: listarEventosCatalogo })
  const [rascunho, setRascunho] = useState(EVENTO_VAZIO)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const salvar = useMutation({
    mutationFn: (dados: typeof EVENTO_VAZIO) => {
      const pedido = { ...dados, descricao: dados.descricao || undefined }
      return editandoId === null
        ? criarEventoCatalogo(pedido)
        : atualizarEventoCatalogo(editandoId, pedido)
    },
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['cadastros', 'eventos'] })
      setRascunho(EVENTO_VAZIO)
      setEditandoId(null)
    },
  })

  return (
    <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <h3 className="font-medium">Catálogo de eventos</h3>
      <p className="text-xs text-slate-500">
        Só evento ativo aparece no seletor de "Gerar eventos".
      </p>
      {lista.data?.length === 0 && <p className="text-sm text-slate-500">Nenhum evento.</p>}
      {lista.data && lista.data.length > 0 && (
        <table className="w-full text-left text-sm">
          <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
            <tr>
              <th className="px-2 py-1.5">#</th>
              <th className="px-2 py-1.5">Código</th>
              <th className="px-2 py-1.5">Nome</th>
              <th className="px-2 py-1.5">Descrição</th>
              <th className="px-2 py-1.5">Ativo</th>
              <th className="px-2 py-1.5" />
            </tr>
          </thead>
          <tbody>
            {lista.data.map((evento) => (
              <tr key={evento.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                <td className="px-2 py-1.5 font-mono text-xs">{evento.id}</td>
                <td className="px-2 py-1.5">{evento.codigo}</td>
                <td className="px-2 py-1.5">{evento.nome}</td>
                <td className="px-2 py-1.5 text-xs text-slate-500">{evento.descricao ?? '—'}</td>
                <td className="px-2 py-1.5">{evento.ativo ? 'sim' : 'não'}</td>
                <td className="px-2 py-1.5 text-right">
                  <button
                    type="button"
                    disabled={!podeEscrever}
                    onClick={() => {
                      setEditandoId(evento.id)
                      setRascunho({
                        codigo: evento.codigo,
                        nome: evento.nome,
                        descricao: evento.descricao ?? '',
                        ativo: evento.ativo,
                      })
                    }}
                    className={CLASSE_BOTAO}
                  >
                    Editar
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {podeEscrever && (
        <form
          onSubmit={(e) => {
            e.preventDefault()
            salvar.mutate(rascunho)
          }}
          className="flex flex-wrap items-end gap-3"
        >
          <Campo rotulo="Código" valor={rascunho.codigo} onChange={(codigo) => setRascunho({ ...rascunho, codigo })} />
          <Campo rotulo="Nome" valor={rascunho.nome} onChange={(nome) => setRascunho({ ...rascunho, nome })} />
          <Campo
            rotulo="Descrição"
            valor={rascunho.descricao}
            onChange={(descricao) => setRascunho({ ...rascunho, descricao })}
          />
          <CampoAtivo valor={rascunho.ativo} onChange={(ativo) => setRascunho({ ...rascunho, ativo })} />
          <AcoesForm
            editando={editandoId !== null}
            salvando={salvar.isPending}
            onCancelar={() => {
              setEditandoId(null)
              setRascunho(EVENTO_VAZIO)
            }}
          />
        </form>
      )}
      <Erro erro={salvar.error} />
    </div>
  )
}

const DEPOSITO_VAZIO = { empresaId: 0, codigo: '', nome: '', ativo: true }

function SecaoDepositos({ podeEscrever }: { podeEscrever: boolean }) {
  const clienteDeConsultas = useQueryClient()
  const lista = useQuery({ queryKey: ['cadastros', 'depositos'], queryFn: listarDepositos })
  const empresas = useQuery({ queryKey: ['cadastros', 'empresas'], queryFn: listarEmpresas })
  const [rascunho, setRascunho] = useState(DEPOSITO_VAZIO)
  const [editandoId, setEditandoId] = useState<number | null>(null)

  const salvar = useMutation({
    mutationFn: (dados: typeof DEPOSITO_VAZIO) => {
      if (editandoId !== null) {
        return atualizarDeposito(editandoId, { codigo: dados.codigo, nome: dados.nome, ativo: dados.ativo })
      }
      if (!dados.empresaId) throw new Error('escolha a empresa do depósito')
      return criarDeposito({ ...dados, empresaId: dados.empresaId })
    },
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['cadastros', 'depositos'] })
      setRascunho(DEPOSITO_VAZIO)
      setEditandoId(null)
    },
  })

  return (
    <div className="space-y-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <h3 className="font-medium">Depósitos</h3>
      {lista.data?.length === 0 && <p className="text-sm text-slate-500">Nenhum depósito.</p>}
      {lista.data && lista.data.length > 0 && (
        <table className="w-full text-left text-sm">
          <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
            <tr>
              <th className="px-2 py-1.5">#</th>
              <th className="px-2 py-1.5">Empresa</th>
              <th className="px-2 py-1.5">Código</th>
              <th className="px-2 py-1.5">Nome</th>
              <th className="px-2 py-1.5">Ativo</th>
              <th className="px-2 py-1.5" />
            </tr>
          </thead>
          <tbody>
            {lista.data.map((deposito) => (
              <tr key={deposito.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                <td className="px-2 py-1.5 font-mono text-xs">{deposito.id}</td>
                <td className="px-2 py-1.5">{deposito.empresa}</td>
                <td className="px-2 py-1.5">{deposito.codigo}</td>
                <td className="px-2 py-1.5">{deposito.nome}</td>
                <td className="px-2 py-1.5">{deposito.ativo ? 'sim' : 'não'}</td>
                <td className="px-2 py-1.5 text-right">
                  <button
                    type="button"
                    disabled={!podeEscrever}
                    onClick={() => {
                      setEditandoId(deposito.id)
                      setRascunho({
                        empresaId: deposito.empresaId,
                        codigo: deposito.codigo,
                        nome: deposito.nome,
                        ativo: deposito.ativo,
                      })
                    }}
                    className={CLASSE_BOTAO}
                  >
                    Editar
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {podeEscrever && (
        <form
          onSubmit={(e) => {
            e.preventDefault()
            salvar.mutate(rascunho)
          }}
          className="flex flex-wrap items-end gap-3"
        >
          <label className="text-sm">
            <span className="mb-1 block font-medium">Empresa</span>
            <select
              aria-label="Empresa do depósito"
              value={rascunho.empresaId || ''}
              disabled={editandoId !== null}
              onChange={(e) => setRascunho({ ...rascunho, empresaId: Number(e.target.value) })}
              className={CLASSE_CAMPO}
            >
              <option value="">escolha…</option>
              {empresas.data?.map((empresa) => (
                <option key={empresa.id} value={empresa.id}>
                  {empresa.nome}
                </option>
              ))}
            </select>
          </label>
          <Campo rotulo="Código" valor={rascunho.codigo} onChange={(codigo) => setRascunho({ ...rascunho, codigo })} />
          <Campo rotulo="Nome" valor={rascunho.nome} onChange={(nome) => setRascunho({ ...rascunho, nome })} />
          <CampoAtivo valor={rascunho.ativo} onChange={(ativo) => setRascunho({ ...rascunho, ativo })} />
          <AcoesForm
            editando={editandoId !== null}
            salvando={salvar.isPending}
            onCancelar={() => {
              setEditandoId(null)
              setRascunho(DEPOSITO_VAZIO)
            }}
          />
        </form>
      )}
      <Erro erro={salvar.error} />
    </div>
  )
}

export function Cadastros() {
  const { sessao } = useAutenticacao()
  const podeEscrever = sessao?.perfis.includes('ADMIN') ?? false

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Cadastros</h2>
        <p className="mt-1 text-sm text-slate-500">
          Empresas, ERPs, catálogo de eventos e depósitos do modelo ERP vivo. Leitura autenticada;
          escrita só ADMIN.
        </p>
      </div>

      {!podeEscrever && (
        <p className="rounded-md bg-amber-50 px-3 py-2 text-sm text-amber-800 dark:bg-amber-950 dark:text-amber-200">
          Seu perfil não é ADMIN: você pode consultar, mas não criar ou editar.
        </p>
      )}

      <SecaoEmpresas podeEscrever={podeEscrever} />
      <SecaoErps podeEscrever={podeEscrever} />
      <SecaoEventos podeEscrever={podeEscrever} />
      <SecaoDepositos podeEscrever={podeEscrever} />
    </section>
  )
}
