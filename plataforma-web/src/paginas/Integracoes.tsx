import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { listarEmpresas, listarErps } from '../api/cadastros'
import { mensagemDeErro } from '../api/cliente'
import { atualizarIntegracao, criarIntegracao, listarIntegracoes } from '../api/integracoes'

const formatadorData = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' })

export function Integracoes() {
  const clienteDeConsultas = useQueryClient()
  const lista = useQuery({ queryKey: ['integracoes'], queryFn: listarIntegracoes })
  const empresas = useQuery({ queryKey: ['cadastros', 'empresas'], queryFn: listarEmpresas })
  const erps = useQuery({ queryKey: ['cadastros', 'erps'], queryFn: listarErps })

  const [nova, setNova] = useState({ empresa: '', erp: '', segredo: '', ativo: true })
  const [rotacionandoId, setRotacionandoId] = useState<number | null>(null)
  const [novaSenha, setNovaSenha] = useState('')
  const [novoAtivo, setNovoAtivo] = useState(true)
  // O segredo em texto so existe nesta resposta: mostrado uma vez e nunca mais.
  const [segredoGerado, setSegredoGerado] = useState<string | null>(null)

  const criar = useMutation({
    mutationFn: () =>
      criarIntegracao({
        empresa: nova.empresa,
        erp: nova.erp,
        segredo: nova.segredo || undefined,
        ativo: nova.ativo,
      }),
    onSuccess: (resultado) => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['integracoes'] })
      clienteDeConsultas.invalidateQueries({ queryKey: ['eventos', 'opcoes'] })
      setSegredoGerado(resultado.segredo)
      setNova({ empresa: '', erp: '', segredo: '', ativo: true })
    },
  })

  const rotacionar = useMutation({
    mutationFn: (id: number) =>
      atualizarIntegracao(id, { segredo: novaSenha || undefined, ativo: novoAtivo }),
    onSuccess: () => {
      clienteDeConsultas.invalidateQueries({ queryKey: ['integracoes'] })
      setRotacionandoId(null)
      setNovaSenha('')
    },
  })

  function submeterCriacao(e: FormEvent) {
    e.preventDefault()
    criar.mutate()
  }

  const campo =
    'rounded-md border border-slate-300 bg-transparent px-2 py-1.5 text-sm dark:border-slate-700'
  const botao =
    'rounded-md border border-slate-300 px-3 py-1.5 text-sm hover:bg-slate-100 disabled:opacity-50 dark:border-slate-700 dark:hover:bg-slate-800'

  return (
    <section className="space-y-5">
      <div>
        <h2 className="text-2xl font-semibold">Integrações</h2>
        <p className="mt-1 text-sm text-slate-500">
          Credencial empresa/ERP com segredo HMAC. A API mascara o segredo nas listagens; o valor
          inteiro aparece só na criação/rotação. Só ADMIN.
        </p>
      </div>

      {segredoGerado && (
        <div className="rounded-md border border-amber-300 bg-amber-50 p-3 text-sm text-amber-900 dark:border-amber-700 dark:bg-amber-950 dark:text-amber-200">
          <p className="font-medium">Segredo criado (copie agora: ele não aparece de novo)</p>
          <code className="mt-1 block break-all font-mono">{segredoGerado}</code>
          <button type="button" onClick={() => setSegredoGerado(null)} className={`${botao} mt-2`}>
            Já copiei
          </button>
        </div>
      )}

      {lista.isError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950 dark:text-red-300">
          {mensagemDeErro(lista.error)}
        </p>
      )}

      <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        {lista.data?.length === 0 && <p className="p-6 text-sm text-slate-500">Nenhuma integração.</p>}
        {lista.data && lista.data.length > 0 && (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
              <tr>
                <th className="px-3 py-2">#</th>
                <th className="px-3 py-2">Empresa</th>
                <th className="px-3 py-2">ERP</th>
                <th className="px-3 py-2">Ativo</th>
                <th className="px-3 py-2">Segredo</th>
                <th className="px-3 py-2">Atualizado em</th>
                <th className="px-3 py-2" />
              </tr>
            </thead>
            <tbody>
              {lista.data.map((integracao) => (
                <tr key={integracao.id} className="border-b border-slate-100 last:border-0 dark:border-slate-800">
                  <td className="px-3 py-2 font-mono text-xs">{integracao.id}</td>
                  <td className="px-3 py-2">{integracao.empresa}</td>
                  <td className="px-3 py-2">{integracao.erp}</td>
                  <td className="px-3 py-2">{integracao.ativo ? 'sim' : 'não'}</td>
                  <td className="px-3 py-2 font-mono text-xs">{integracao.segredoMascarado}</td>
                  <td className="px-3 py-2 text-xs text-slate-500">
                    {formatadorData.format(new Date(integracao.atualizadoEm))}
                  </td>
                  <td className="px-3 py-2 text-right">
                    <button
                      type="button"
                      onClick={() => {
                        setRotacionandoId(rotacionandoId === integracao.id ? null : integracao.id)
                        setNovaSenha('')
                        setNovoAtivo(integracao.ativo)
                      }}
                      className={botao}
                    >
                      {rotacionandoId === integracao.id ? 'Fechar' : 'Segredo/ativo'}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      {rotacionandoId !== null && (
        <form
          onSubmit={(e) => {
            e.preventDefault()
            rotacionar.mutate(rotacionandoId)
          }}
          className="flex flex-wrap items-end gap-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900"
        >
          <h3 className="w-full font-medium">Integração #{rotacionandoId}</h3>
          <label className="text-sm">
            <span className="mb-1 block font-medium">Novo segredo (vazio = mantém)</span>
            <input
              value={novaSenha}
              onChange={(e) => setNovaSenha(e.target.value)}
              className={campo}
            />
          </label>
          <label className="flex items-end gap-2 pb-1.5 text-sm">
            <input type="checkbox" checked={novoAtivo} onChange={(e) => setNovoAtivo(e.target.checked)} />
            ativo
          </label>
          <button
            type="submit"
            disabled={rotacionar.isPending}
            className="rounded-md bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-60"
          >
            {rotacionar.isPending ? 'Salvando…' : 'Salvar'}
          </button>
          {rotacionar.isError && (
            <p role="alert" className="text-sm text-red-700 dark:text-red-300">
              {mensagemDeErro(rotacionar.error)}
            </p>
          )}
        </form>
      )}

      <form
        onSubmit={submeterCriacao}
        className="flex flex-wrap items-end gap-3 rounded-lg border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900"
      >
        <h3 className="w-full font-medium">Nova integração</h3>
        <label className="text-sm">
          <span className="mb-1 block font-medium">Empresa</span>
          <select
            aria-label="Empresa da integração"
            value={nova.empresa}
            onChange={(e) => setNova({ ...nova, empresa: e.target.value })}
            className={campo}
          >
            <option value="">escolha…</option>
            {empresas.data?.map((empresa) => (
              <option key={empresa.id} value={empresa.nome}>
                {empresa.nome}
              </option>
            ))}
          </select>
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">ERP</span>
          <select
            aria-label="ERP da integração"
            value={nova.erp}
            onChange={(e) => setNova({ ...nova, erp: e.target.value })}
            className={campo}
          >
            <option value="">escolha…</option>
            {erps.data?.map((erp) => (
              <option key={erp.id} value={erp.codigo}>
                {erp.codigo} - {erp.nome}
              </option>
            ))}
          </select>
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">Segredo (vazio = API gera)</span>
          <input value={nova.segredo} onChange={(e) => setNova({ ...nova, segredo: e.target.value })} className={campo} />
        </label>
        <label className="flex items-end gap-2 pb-1.5 text-sm">
          <input type="checkbox" checked={nova.ativo} onChange={(e) => setNova({ ...nova, ativo: e.target.checked })} />
          ativo
        </label>
        <button
          type="submit"
          disabled={criar.isPending}
          className="rounded-md bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-60"
        >
          {criar.isPending ? 'Criando…' : 'Criar integração'}
        </button>
        {criar.isError && (
          <p role="alert" className="text-sm text-red-700 dark:text-red-300">
            {mensagemDeErro(criar.error)}
          </p>
        )}
      </form>
    </section>
  )
}
