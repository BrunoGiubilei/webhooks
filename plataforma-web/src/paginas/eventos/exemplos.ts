// Exemplos de body por evento.
//
// Regra: todo exemplo é JSON válido e segue o contrato que o consumidor valida
// (PayloadJson no handler, ValidadorVenda na borda). Assim o botão de "sucesso"
// nunca gera um evento que já nasce fadado a virar status 4.
//
// Os identificadores (numero/documento) são únicos a cada geração: enviar o
// mesmo exemplo duas vezes cria eventos novos de verdade, em vez de cair na
// deduplicação por hash_body (status 5).

export interface ExemploBody {
  evento: string
  rotulo: string
}

export interface LinhaExemplo {
  evento: string
  body: string
}

function uuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `${Date.now().toString(16)}-${Math.random().toString(16).slice(2, 10)}`
}

function idCurto(): string {
  return uuid().slice(0, 8).toUpperCase()
}

function serializar(valor: unknown): string {
  return JSON.stringify(valor, null, 2)
}

const corpoProdutos = () =>
  serializar({
    sku: 'QM-500',
    codbarras: '7891234567890',
    nome: 'Queijo Minas 500g',
    unidade: 'UN',
    ativo: true,
  })

const corpoEstoque = () =>
  serializar({
    sku: 'QM-500',
    deposito: '01',
    tipo: 'ENTRADA',
    quantidade: 12,
    motivo: 'COMPRA',
    documento: `MOV-${idCurto()}`,
  })

const corpoNotaFiscal = () =>
  serializar({
    numero: `NF-${idCurto()}`,
    deposito: '01',
    motivo: 'COMPRA',
    itens: [
      { sku: 'QM-500', quantidade: 10 },
      { sku: 'QM-500', quantidade: 2 },
    ],
  })

const corpoVendas = () =>
  serializar({
    numero: `P-${idCurto()}`,
    cliente: 'Cliente de estudo',
    clienteDocumento: '529.982.247-25',
    deposito: '01',
    itens: [{ sku: 'QM-500', quantidade: 2 }],
  })

const corpoGenerico = () => serializar({ pedido: uuid(), data: new Date().toISOString() })

const GERADORES: Record<string, () => string> = {
  ESTOQUE: corpoEstoque,
  PRODUTOS: corpoProdutos,
  NOTA_FISCAL: corpoNotaFiscal,
  VENDAS: corpoVendas,
}

/**
 * Body válido para o evento. Evento sem gerador próprio cai no genérico:
 * sem handler, o consumidor registra sucesso ("sem regra de domínio").
 */
export function gerarExemplo(evento: string): string {
  return (GERADORES[evento] ?? corpoGenerico)()
}

/** O consumidor procura a substring exata: sem espaço depois dos dois-pontos. */
export function gerarFalha(): string {
  return JSON.stringify({ falhar: true, id: uuid() })
}

/** Botões de exemplo do envio único (o de sucesso segue o evento selecionado). */
export const EXEMPLOS_BODY: ExemploBody[] = [
  { evento: 'ESTOQUE', rotulo: 'Body de estoque' },
  { evento: 'PRODUTOS', rotulo: 'Body de produtos' },
  { evento: 'NOTA_FISCAL', rotulo: 'Body de nota fiscal' },
  { evento: 'VENDAS', rotulo: 'Body de vendas' },
]

// O que precisa existir no banco para o exemplo terminar em status 3.
const PRE_REQUISITOS: Record<string, string> = {
  PRODUTOS: 'Cria/atualiza o produto QM-500: é o único exemplo que não depende de cadastro anterior.',
  ESTOQUE: 'Precisa do produto QM-500 ativo e do depósito 01. Envie PRODUTOS antes se o produto não existir.',
  NOTA_FISCAL: 'Precisa do produto QM-500 ativo e do depósito 01.',
  VENDAS: 'Precisa do produto QM-500 com saldo no depósito 01 (envie PRODUTOS e ESTOQUE antes).',
}

export function preRequisito(evento: string): string | null {
  return PRE_REQUISITOS[evento] ?? null
}

export interface SituacaoJson {
  valido: boolean
  erro?: string
}

/** Validação local só para avisar na tela: o body vai como texto, como digitado. */
export function analisarJson(texto: string): SituacaoJson {
  try {
    JSON.parse(texto)
    return { valido: true }
  } catch (erro) {
    return { valido: false, erro: erro instanceof Error ? erro.message : 'JSON inválido' }
  }
}

/** Fluxo que funciona do zero: PRODUTOS cria o SKU antes dos eventos de estoque. */
export function cenarioFluxoCompleto(): LinhaExemplo[] {
  return ['PRODUTOS', 'ESTOQUE', 'NOTA_FISCAL', 'VENDAS'].map((evento) => ({
    evento,
    body: gerarExemplo(evento),
  }))
}

/** Mistura de eventos para observar concorrência (e a ordem por chave Kafka). */
export function cenarioRajada(): LinhaExemplo[] {
  return ['PRODUTOS', 'ESTOQUE', 'ESTOQUE', 'NOTA_FISCAL', 'VENDAS', 'VENDAS'].map((evento) => ({
    evento,
    body: gerarExemplo(evento),
  }))
}
