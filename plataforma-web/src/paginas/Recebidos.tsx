import { EmConstrucao } from '../componentes/EmConstrucao'

export function Recebidos() {
  return (
    <EmConstrucao
      titulo="Eventos recebidos"
      descricao="Lista de eventos com filtros por status, empresa, ERP, evento e texto, paginação e detalhe (GET /api/eventos)."
    />
  )
}
