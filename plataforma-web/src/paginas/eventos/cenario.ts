import { mensagemDeErro } from '../../api/cliente'

/** Como o cenário dispara as linhas. */
export type ModoCenario = 'simultaneo' | 'sequencial'

export interface LinhaCenario {
  id: number
  evento: string
  body: string
}

export interface ResultadoEnvio {
  ok: boolean
  mensagem: string
  ms: number
}

/**
 * Dispara as linhas medindo cada uma.
 *
 * - simultâneo: `Promise.all` das chamadas (todas saem juntas);
 * - sequencial: espera o resultado de uma antes de começar a próxima.
 *
 * O erro de uma linha é capturado e vira resultado daquela linha: não derruba
 * as outras. Devolve quando todas terminaram.
 */
export async function dispararCenario(
  linhas: LinhaCenario[],
  enviar: (linha: LinhaCenario) => Promise<void>,
  modo: ModoCenario,
  aoResultado: (id: number, resultado: ResultadoEnvio) => void,
): Promise<void> {
  async function medir(linha: LinhaCenario): Promise<void> {
    const inicio = performance.now()
    try {
      await enviar(linha)
      aoResultado(linha.id, {
        ok: true,
        mensagem: '202 - aceito no Kafka',
        ms: Math.round(performance.now() - inicio),
      })
    } catch (erro) {
      aoResultado(linha.id, {
        ok: false,
        mensagem: mensagemDeErro(erro),
        ms: Math.round(performance.now() - inicio),
      })
    }
  }

  if (modo === 'sequencial') {
    for (const linha of linhas) {
      await medir(linha)
    }
  } else {
    await Promise.all(linhas.map(medir))
  }
}
