#!/usr/bin/env python3
"""Painel local no lugar do Datadog: le /actuator/prometheus e desenha a serie.

Uso:
    ./.venv/bin/streamlit run scripts/painel.py
    ./.venv/bin/streamlit run scripts/painel.py --server.port 8501

Licao que vale para o Datadog: counter e cumulativo (o painel deriva d/dt),
gauge e instantaneo (plota direto). Tag e dimensao: aqui so usamos
`resultado` e `status`, nunca `empresa` (cardinalidade).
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

# Cores fixas por serie: o significado do resultado manda na cor, nao a ordem
# das colunas (o padrao do Streamlit pintava "sucesso" de vermelho).
CORES_EVENTOS = {
    "sucesso": "#2e7d32",            # verde
    "duplicado": "#f9a825",          # ambar
    "falha": "#c62828",              # vermelho
    "reentrega tecnica": "#1565c0",  # azul
}
CORES_LAG = {"lag": "#6a1b9a"}       # roxo
CORES_LATENCIA = {"latencia max": "#00695c"}  # verde-petroleo


def grafico_linhas(tabela: pd.DataFrame, cores: dict, escala: str = "linear", altura: int = 280):
    """Linhas com cor fixa por serie, legenda e tooltip."""
    dados = tabela.reset_index().melt(id_vars="ts", var_name="serie", value_name="valor")
    eixo_y = alt.Y(
        "valor:Q",
        title=None,
        scale=alt.Scale(type="log" if escala == "log" else "linear",
                        zero=escala != "log"),
    )
    return (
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
        "lag_total": soma("kafka_consumer_fetch_manager_records_lag_max"),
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
    if escala == "log":
        # log(0) nao existe: poe um piso visual para a serie nao sumir
        eventos_por_s = eventos_por_s.mask(eventos_por_s <= 0, 0.01)

    c1, c2, c3, c4 = st.columns(4)
    c1.metric("eventos/s", f"{eventos_por_s.iloc[-1].sum():.1f}")
    c2.metric("falhas/min", f"{taxas['falha'].iloc[-1] * 60:.1f}")
    c3.metric("lag agora", f"{tabela['lag_total'].iloc[-1]:.0f}")
    c4.metric("latencia max (s)", f"{tabela['latencia_max'].iloc[-1]:.3f}")

    st.subheader("Eventos por segundo, por resultado (derivado do counter)")
    st.altair_chart(
        grafico_linhas(eventos_por_s, CORES_EVENTOS, escala),
        width="stretch",
    )

    st.subheader("Lag do consumidor (gauge: soma das particoes com leitura)")
    st.altair_chart(
        grafico_linhas(tabela[["lag_total"]].rename(columns={"lag_total": "lag"}), CORES_LAG),
        width="stretch",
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
