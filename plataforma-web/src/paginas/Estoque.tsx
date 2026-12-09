import { EmConstrucao } from '../componentes/EmConstrucao'

export function Estoque() {
  return (
    <EmConstrucao
      titulo="Estoque"
      descricao="Saldos por produto/depósito e movimentações do ledger (GET /api/estoque e /api/estoque/movimentacoes)."
    />
  )
}
