import { EmConstrucao } from '../componentes/EmConstrucao'

export function Dlt() {
  return (
    <EmConstrucao
      titulo="DLT"
      descricao="Mensagens do dead letter topic e reprocessamento (ADMIN) via GET /api/dlt e POST /api/dlt/{id}/reprocessar."
    />
  )
}
