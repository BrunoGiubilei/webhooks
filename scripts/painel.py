#!/usr/bin/env python3
"""Painel local no lugar do Datadog: le /actuator/prometheus e desenha a serie.

Uso:
    ./.venv/bin/streamlit run scripts/painel.py
    ./.venv/bin/streamlit run scripts/painel.py --server.port 8501

Licao que vale para o Datadog: counter e cumulativo (o painel deriva d/dt),
gauge e instantaneo (plota direto). Tag e dimensao: aqui so usamos
`resultado` e `status`, nunca `empresa` (cardinalidade).

Duas licoes que este painel mostra na pratica:

- lag do cliente (records-lag-max) congela quando o consumidor esta no backoff
  do retry, porque o gauge so e atualizado durante o fetch. O lag do broker
  (log-end-offset - offset commitado) continua subindo. Por isso os dois
  aparecem no mesmo grafico.
- counter (o que a aplicacao contou) x gauge de status (o que o banco tem)
  devem contar a mesma historia. Quando divergem, alguem esta errado.
"""

import datetime as dt
import urllib.error
import urllib.request
from pathlib import Path

import altair as alt
import pandas as pd
import streamlit as st

st.set_page_config(page_title="Webhooks — metricas", layout="wide")

CONTADORES = ["sucesso", "duplicado", "falha", "reentrega", "consumo", "http_webhooks"]

# Capacidade medida nesta maquina (~200 req/s de consumo). E referencia do
# ambiente, nao constante do sistema: serve para o grafico contar a historia
# sem voce precisar lembrar o numero.
CAPACIDADE_REQ_S = 200

# Amostras da media movel do grafico de consistencia (2 s por amostra = 30 s).
SUAVIZACAO_AMOSTRAS = 15

# Cores fixas por serie: o significado do resultado manda na cor, nao a ordem
# das colunas (o padrao do Streamlit pintava "sucesso" de vermelho).
CORES_EVENTOS = {
    "sucesso": "#2e7d32",            # verde
    "duplicado": "#f9a825",          # ambar
    "falha": "#c62828",              # vermelho
    "reentrega tecnica": "#1565c0",  # azul
}
CORES_LAG = {
    "lag broker": "#6a1b9a",         # roxo (verdade)
    "lag cliente": "#b39ddb",        # lilas (congela no retry)
}
CORES_LATENCIA = {"latencia max": "#00695c"}  # verde-petroleo


def com_regra(grafico, valor: float, rotulo: str):
    """Linha horizontal tracejada com rotulo (ex.: capacidade do consumidor)."""
    base = pd.DataFrame({"y": [valor]})
    linha = (
        alt.Chart(base)
        .mark_rule(color="#9e9e9e", strokeDash=[4, 4])
        .encode(y="y:Q")
    )
    texto = (
        alt.Chart(base.assign(rotulo=rotulo))
        .mark_text(align="left", baseline="bottom", color="#9e9e9e", fontSize=11)
        .encode(x=alt.value(8), y="y:Q", text="rotulo:N")
    )
    return grafico + linha + texto


def grafico_linhas(tabela: pd.DataFrame, cores: dict, escala: str = "linear",
                   altura: int = 280, regra=None):
    """Linhas com cor fixa por serie, legenda e tooltip."""
    dados = tabela.reset_index().melt(id_vars="ts", var_name="serie", value_name="valor")
    eixo_y = alt.Y(
        "valor:Q",
        title=None,
        scale=alt.Scale(type="log" if escala == "log" else "linear",
                        zero=escala != "log"),
    )
    grafico = (
        alt.Chart(dados)
        .mark_line(strokeWidth=2)
        .encode(
            x=alt.X("ts:T", title=None),
            y=eixo_y,
            color=alt.Color(
                "serie:N",
                title=None,
                scale=alt.Scale(domain=list(cores), range=list(cores.values())),
            ),
            tooltip=[
                alt.Tooltip("ts:T", title="hora", format="%H:%M:%S"),
                alt.Tooltip("serie:N", title="serie"),
                alt.Tooltip("valor:Q", title="valor", format=".2f"),
            ],
        )
        .properties(height=altura)
    )
    if regra is not None:
        grafico = com_regra(grafico, regra[0], regra[1])
    return grafico


def grafico_consistencia(taxas: pd.DataFrame, taxas_status: pd.DataFrame,
                         escala: str, altura: int = 280):
    """Contador x estado do banco: mesma unidade (por segundo), linhas pareadas.

    A cor diz o tipo de evento (falha/duplicado); o tracejado diz a fonte
    (contador da aplicacao x linhas no banco). As duas linhas de cada par
    devem andar coladas.
    """
    dados = []
    # O counter e lido a cada ~2 s; o gauge de status so muda quando o
    # @Scheduled roda (5 s). Comparar as duas taxas ponto a ponto gera uma
    # "escada" que parece divergencia. Media movel nos dois lados deixa a
    # comparacao justa (e a divergencia real aparece como separacao das linhas).
    for par, origem, serie in (
        ("falhas", "contador", taxas["falha"].clip(lower=0)),
        ("falhas", "banco", taxas_status["status_4"].clip(lower=0)),
        ("duplicados", "contador", taxas["duplicado"].clip(lower=0)),
        ("duplicados", "banco", taxas_status["status_5"].clip(lower=0)),
    ):
        serie = serie.rolling(SUAVIZACAO_AMOSTRAS, min_periods=1).mean()
        if escala == "log":
            serie = serie.mask(serie <= 0, 0.01)
        for ts, valor in serie.items():
            dados.append({"ts": ts, "par": par, "origem": origem, "valor": valor})

    tabela = pd.DataFrame(dados)
    return (
        alt.Chart(tabela)
        .mark_line(strokeWidth=2)
        .encode(
            x=alt.X("ts:T", title=None),
            y=alt.Y("valor:Q", title=None,
                    scale=alt.Scale(type="log" if escala == "log" else "linear",
                                    zero=escala != "log")),
            color=alt.Color(
                "par:N",
                title="evento",
                scale=alt.Scale(domain=["falhas", "duplicados"],
                                range=["#c62828", "#f9a825"]),
            ),
            strokeDash=alt.StrokeDash(
                "origem:N",
                title="fonte",
                scale=alt.Scale(domain=["contador", "banco"],
                                range=[[1, 0], [6, 4]]),
            ),
            tooltip=[
                alt.Tooltip("ts:T", title="hora", format="%H:%M:%S"),
                alt.Tooltip("par:N", title="evento"),
                alt.Tooltip("origem:N", title="fonte"),
                alt.Tooltip("valor:Q", title="por segundo", format=".2f"),
            ],
        )
        .properties(height=altura)
    )


# O scripts/cenarios.sh escreve aqui quando comeca um cenario. O painel usa o
# mtime para zerar o historico: assim um pico de 600 req/s nao achata o teste
# seguinte de 6 eventos (a janela antiga nao fica "dominando" o grafico).
MARCO = Path(__file__).resolve().parent.parent / "app-cenario.marco"


def ler_marco():
    if not MARCO.exists():
        return None, ""
    try:
        return MARCO.stat().st_mtime, MARCO.read_text(encoding="utf-8").strip()
    except OSError:
        return None, ""


def ler_metricas(url: str) -> dict:
    """Le o endpoint OpenMetrics e devolve as series que o painel usa."""
    with urllib.request.urlopen(url, timeout=5) as resposta:
        texto = resposta.read().decode("utf-8")

    series = {}
    for linha in texto.splitlines():
        if not linha or linha.startswith("#"):
            continue
        nome_e_rotulos, _, valor = linha.rpartition(" ")
        try:
            numero = float(valor)
        except ValueError:
            continue
        nome, _, rotulos = nome_e_rotulos.partition("{")
        tags = {}
        if rotulos:
            for par in rotulos.rstrip("}").split(","):
                chave, _, conteudo = par.partition("=")
                tags[chave] = conteudo.strip('"')
        series[(nome, tuple(sorted(tags.items())))] = numero

    def soma(nome: str, **filtros) -> float:
        """Soma as series que casam com os filtros. NaN e ignorado de proposito."""
        total = 0.0
        for (serie, tags), numero in series.items():
            if serie != nome or numero != numero:  # numero != numero => NaN
                continue
            mapa = dict(tags)
            if all(mapa.get(k) == v for k, v in filtros.items()):
                total += numero
        return total

    def maior(nome: str, **filtros) -> float:
        valores = []
        for (serie, tags), numero in series.items():
            if serie != nome or numero != numero:
                continue
            mapa = dict(tags)
            if all(mapa.get(k) == v for k, v in filtros.items()):
                valores.append(numero)
        return max(valores) if valores else 0.0

    eventos = "webhook_eventos_total"
    return {
        "sucesso": soma(eventos, resultado="sucesso"),
        "duplicado": soma(eventos, resultado="duplicado"),
        "falha": soma(eventos, resultado="falha"),
        "reentrega": soma(eventos, resultado="reentrega"),
        "consumo": soma("kafka_consumer_fetch_manager_records_consumed_total"),
        "http_webhooks": soma("http_server_requests_seconds_count", uri="/webhooks"),
        # lag do cliente: gauge calculado no fetch, congela no retry
        "lag_cliente": soma("kafka_consumer_fetch_manager_records_lag_max"),
        # lag do broker: log-end-offset - offset commitado (a verdade)
        "lag_broker": soma("webhook_lag_broker_mensagens"),
        # estado do banco (gauge): quantas linhas por status existem agora
        "status_3": soma("webhook_status", status="3"),
        "status_4": soma("webhook_status", status="4"),
        "status_5": soma("webhook_status", status="5"),
        "latencia_max": maior("http_server_requests_seconds_max", uri="/webhooks"),
    }


st.title("Webhooks — metricas em tempo real")
st.caption("Os mesmos numeros que iriam para o Datadog, lidos de /actuator/prometheus")

with st.sidebar:
    url = st.text_input("Endpoint", "http://localhost:8080/actuator/prometheus")
    intervalo = st.slider("Atualizar a cada (s)", 1, 10, 2)
    janela_s = st.select_slider(
        "Janela",
        options=[30, 60, 120, 300, 900],
        value=120,
        format_func=lambda s: f"{s}s" if s < 60 else f"{s // 60} min",
        help="Janela curta deixa visivel um teste pequeno logo depois de um pico grande",
    )
    if st.button("Limpar historico"):
        st.session_state.historico = []
    escala = st.radio(
        "Escala do eixo Y",
        ["linear", "log"],
        horizontal=True,
        help="log deixa um teste de 6 eventos visivel ao lado de um pico de 600",
    )

with st.expander("Como ler este painel"):
    st.markdown(
        f"""
- **eventos/s** e **falhas/min** sao **derivados** do counter `webhook_eventos_total`
  (`Δvalor / Δt`). Counter nunca volta atras: reiniciar a app zera a contagem.
- **lag broker** = `log-end-offset - offset commitado`, lido do Kafka. E a verdade
  sobre quanto falta consumir.
- **lag cliente** = `records-lag-max` do Micrometer. Ele so atualiza **durante o
  fetch**: quando o consumidor esta preso no retry, congela no ultimo valor.
  Lag broker subindo com lag cliente reto = consumidor travado, nao fila vazia.
- **consistencia**: linha cheia e o que a aplicacao **contou**; tracejada e o que
  o **banco** tem. Os pares devem andar colados (media movel de 30 s: o counter e
  lido a cada 2 s e o gauge de status a cada 5 s); divergencia = bug de
  instrumentacao ou de gravacao.
- A linha cinza tracejada em {CAPACIDADE_REQ_S} req/s e a capacidade medida do
  consumidor nesta maquina. Acima dela a fila cresce.
"""
    )


def coletar(url: str, janela_s: int) -> list:
    """Guarda uma amostra por execucao; o historico vive na sessao."""
    amostra = {"ts": dt.datetime.now(), **ler_metricas(url)}
    historico = st.session_state.setdefault("historico", [])
    historico.append(amostra)
    limite = amostra["ts"] - dt.timedelta(seconds=janela_s)
    st.session_state.historico = [a for a in historico if a["ts"] >= limite]
    return st.session_state.historico


@st.fragment(run_every=f"{intervalo}s")
def painel():
    mtime, nome_cenario = ler_marco()
    if mtime is not None and mtime != st.session_state.get("marco_mtime"):
        # cenario novo comecou: comeca o grafico do zero
        st.session_state.historico = []
        st.session_state.marco_mtime = mtime

    erro = None
    try:
        historico = coletar(url, janela_s)
    except (urllib.error.URLError, TimeoutError, OSError) as excecao:
        # App fora do ar: mantem o grafico do historico e avisa, em vez de apagar a tela.
        historico = st.session_state.get("historico", [])
        erro = f"nao consegui ler {url}: {excecao}"

    if nome_cenario:
        st.caption(f"cenario em curso: **{nome_cenario}**")

    if len(historico) < 2:
        if erro:
            st.error(erro)
        else:
            st.info("coletando a primeira amostra...")
        return

    if erro:
        st.error(erro)

    tabela = pd.DataFrame(historico).set_index("ts")
    segundos = tabela.index.to_series().diff().dt.total_seconds()
    # counter -> taxa: d(valor)/dt. O primeiro ponto vira 0.
    taxas = tabela[CONTADORES].diff().div(segundos, axis=0).fillna(0)
    eventos_por_s = (
        taxas[["sucesso", "duplicado", "falha", "reentrega"]]
        .clip(lower=0)
        .rename(columns={"reentrega": "reentrega tecnica"})
    )
    # gauge de status -> linhas novas por segundo (mesma unidade do counter)
    taxas_status = (
        tabela[["status_4", "status_5"]]
        .diff()
        .div(segundos, axis=0)
        .fillna(0)
    )
    if escala == "log":
        # log(0) nao existe: poe um piso visual para a serie nao sumir
        eventos_por_s = eventos_por_s.mask(eventos_por_s <= 0, 0.01)

    c1, c2, c3, c4, c5 = st.columns(5)
    c1.metric("eventos/s", f"{eventos_por_s.iloc[-1].sum():.1f}")
    c2.metric("falhas/min", f"{taxas['falha'].iloc[-1] * 60:.1f}")
    c3.metric(
        "lag broker",
        f"{tabela['lag_broker'].iloc[-1]:.0f}",
        help="log-end-offset - offset commitado, lido do Kafka",
    )
    c4.metric(
        "lag cliente",
        f"{tabela['lag_cliente'].iloc[-1]:.0f}",
        help="gauge do cliente: congela quando o consumidor nao faz fetch",
    )
    c5.metric("latencia max (s)", f"{tabela['latencia_max'].iloc[-1]:.3f}")

    st.subheader("Eventos por segundo, por resultado (derivado do counter)")
    st.altair_chart(
        grafico_linhas(
            eventos_por_s,
            CORES_EVENTOS,
            escala,
            regra=(CAPACIDADE_REQ_S, f"capacidade medida ~{CAPACIDADE_REQ_S} req/s"),
        ),
        width="stretch",
    )

    st.subheader("Lag do consumidor: broker (verdade) x cliente (congela no retry)")
    st.altair_chart(
        grafico_linhas(
            tabela[["lag_broker", "lag_cliente"]].rename(
                columns={"lag_broker": "lag broker", "lag_cliente": "lag cliente"}
            ),
            CORES_LAG,
        ),
        width="stretch",
    )
    st.caption(
        "Lag broker > 0 com lag cliente = 0 significa consumidor travado (retry, "
        "rebalance, poll lento) — nao fila vazia."
    )

    st.subheader("Consistencia: contador (cheio) x banco (tracejado), por segundo")
    st.altair_chart(grafico_consistencia(taxas, taxas_status, escala), width="stretch")
    st.caption(
        "Os pares falhas/status 4 e duplicados/status 5 devem andar colados "
        "(media movel de 30 s: o counter e lido a cada 2 s e o gauge de status "
        "a cada 5 s). Se o contador sobe e o banco nao, o registro nao commitou; "
        "se o banco sobe e o contador nao, a metrica foi registrada no lugar errado."
    )

    st.subheader("Latencia maxima do POST /webhooks (s)")
    st.altair_chart(
        grafico_linhas(
            tabela[["latencia_max"]].rename(columns={"latencia_max": "latencia max"}),
            CORES_LATENCIA,
        ),
        width="stretch",
    )

    st.caption(f"ultima leitura {historico[-1]['ts'].strftime('%H:%M:%S')} · "
               f"{len(historico)} amostras · janela {janela_s}s")


painel()
