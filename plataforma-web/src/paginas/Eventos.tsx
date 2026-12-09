import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { listarEventosCatalogo } from '../api/cadastros'
import { mensagemDeErro } from '../api/cliente'
import { buscarOpcoes } from '../api/eventos'
import { Cenario } from './eventos/Cenario'
import { EnvioUnico } from './eventos/EnvioUnico'
import { campo, cartao } from './eventos/estilos'
import { SimulacaoCarga } from './eventos/SimulacaoCarga'

const ABAS = [
  { id: 'unico', rotulo: 'Um evento' },
  { id: 'cenario', rotulo: 'Cenário multi-evento' },
  { id: 'carga', rotulo: 'Simulação de carga' },
] as const

type Aba = (typeof ABAS)[number]['id']

export function Eventos() {
  const [aba, setAba] = useState<Aba>('unico')
  const [empresa, setEmpresa] = useState('')
  const [erp, setErp] = useState('')

  const opcoes = useQuery({ queryKey: ['eventos', 'opcoes'], queryFn: buscarOpcoes })
  const catalogo = useQuery({ queryKey: ['cadastros', 'eventos'], queryFn: listarEventosCatalogo })

  const integracoes = opcoes.data?.integracoes ?? []
  const empresas = [...new Set(integracoes.map((i) => i.empresa))].sort()
  // Valores derivados: se a lista muda, o selecionado cai para um existente (sem useEffect).
  const empresaAtual = empresas.includes(empresa) ? empresa : (empresas[0] ?? '')
  const erps = integracoes
    .filter((i) => i.empresa === empresaAtual)
    .map((i) => i.erp)
    .sort()
  const erpAtual = erps.includes(erp) ? erp : (erps[0] ?? '')
  // Sem integração cadastrada a tela aceita texto livre (o envio vai falhar com 404).
  const empresaEfetiva = empresas.length > 0 ? empresaAtual : empresa
  const erpEfetivo = empresas.length > 0 ? erpAtual : erp

  const eventosAtivos = catalogo.data?.filter((e) => e.ativo).map((e) => e.codigo) ?? []

  return (
    <section className="space-y-5">
      <header>
        <h2 className="text-2xl font-semibold">Gerar eventos</h2>
        <p className="mt-1 max-w-3xl text-sm text-slate-500">
          Envie webhooks pelo mesmo caminho do receptor: a API do console resolve o segredo da
          integração, assina com HMAC-SHA256 e publica no Kafka. O console nunca vê o segredo.
        </p>
      </header>

      <div className={cartao}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="font-medium">Destino</h3>
          <span className="text-xs text-slate-500">
            o par empresa + ERP escolhe a integração e o segredo HMAC
          </span>
        </div>

        <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:max-w-xl">
          {empresas.length > 0 ? (
            <>
              <label className="text-sm">
                <span className="mb-1 block font-medium">Empresa</span>
                <select
                  aria-label="Empresa"
                  value={empresaAtual}
                  onChange={(e) => setEmpresa(e.target.value)}
                  className={`${campo} w-full`}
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
                  className={`${campo} w-full`}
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
                <input
                  aria-label="Empresa"
                  value={empresa}
                  onChange={(e) => setEmpresa(e.target.value)}
                  className={`${campo} w-full`}
                />
              </label>
              <label className="text-sm">
                <span className="mb-1 block font-medium">ERP (livre)</span>
                <input
                  aria-label="ERP"
                  value={erp}
                  onChange={(e) => setErp(e.target.value)}
                  className={`${campo} w-full`}
                />
              </label>
            </>
          )}
        </div>

        {!opcoes.isLoading && empresas.length === 0 && (
          <p className="mt-2 text-xs text-amber-600">
            Nenhuma integração cadastrada: o envio vai responder 404 até cadastrar uma em
            Integrações.
          </p>
        )}
        {opcoes.isError && (
          <p role="alert" className="mt-2 text-sm text-red-600">
            {mensagemDeErro(opcoes.error)}
          </p>
        )}
      </div>

      <div>
        <div
          role="tablist"
          aria-label="Modo de geração"
          className="flex flex-wrap gap-1 rounded-lg bg-slate-100 p-1 dark:bg-slate-900"
        >
          {ABAS.map((item) => (
            <button
              key={item.id}
              type="button"
              role="tab"
              id={`aba-${item.id}`}
              aria-selected={aba === item.id}
              aria-controls={`painel-${item.id}`}
              onClick={() => setAba(item.id)}
              className={`rounded-md px-3 py-1.5 text-sm font-medium transition ${
                aba === item.id
                  ? 'bg-white text-slate-900 shadow-sm dark:bg-slate-800 dark:text-slate-100'
                  : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'
              }`}
            >
              {item.rotulo}
            </button>
          ))}
        </div>

        <div
          role="tabpanel"
          id={`painel-${aba}`}
          aria-labelledby={`aba-${aba}`}
          className="pt-4"
        >
          {aba === 'unico' && (
            <EnvioUnico empresa={empresaEfetiva} erp={erpEfetivo} eventos={eventosAtivos} />
          )}
          {aba === 'cenario' && (
            <Cenario empresa={empresaEfetiva} erp={erpEfetivo} eventos={eventosAtivos} />
          )}
          {aba === 'carga' && <SimulacaoCarga />}
        </div>
      </div>
    </section>
  )
}
