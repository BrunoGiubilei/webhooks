export function EmConstrucao({ titulo, descricao }: { titulo: string; descricao: string }) {
  return (
    <section>
      <h2 className="text-2xl font-semibold">{titulo}</h2>
      <p className="mt-2 max-w-2xl text-slate-600 dark:text-slate-400">{descricao}</p>
      <div className="mt-6 rounded-lg border border-dashed border-slate-300 p-8 text-center text-sm text-slate-500 dark:border-slate-700">
        Tela em construção (fase 1). O Streamlit continua sendo a referência até a fase 2/3.
      </div>
    </section>
  )
}
