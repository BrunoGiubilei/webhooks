const ESTILOS: Record<number, { rotulo: string; classe: string }> = {
  1: {
    rotulo: '1 pendente',
    classe: 'bg-amber-100 text-amber-800 dark:bg-amber-900 dark:text-amber-200',
  },
  2: {
    rotulo: '2 iniciado',
    classe: 'bg-blue-100 text-blue-800 dark:bg-blue-900 dark:text-blue-200',
  },
  3: {
    rotulo: '3 sucesso',
    classe: 'bg-emerald-100 text-emerald-800 dark:bg-emerald-900 dark:text-emerald-200',
  },
  4: {
    rotulo: '4 erro',
    classe: 'bg-red-100 text-red-800 dark:bg-red-900 dark:text-red-200',
  },
  5: {
    rotulo: '5 cancelado/duplicado',
    classe: 'bg-slate-200 text-slate-700 dark:bg-slate-800 dark:text-slate-300',
  },
}

export function rotuloStatus(status: number): string {
  return ESTILOS[status]?.rotulo ?? `status ${status}`
}

export function StatusEvento({ status }: { status: number }) {
  const estilo = ESTILOS[status]
  return (
    <span
      className={`inline-block whitespace-nowrap rounded-full px-2 py-0.5 text-xs font-medium ${
        estilo?.classe ?? 'bg-slate-200 text-slate-700'
      }`}
    >
      {rotuloStatus(status)}
    </span>
  )
}
