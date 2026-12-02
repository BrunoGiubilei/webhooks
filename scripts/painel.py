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

import pandas as pd
import streamlit as st

st.set_page_config(page_title="Webhooks — metricas", layout="wide")

CONTADORES = ["sucesso", "duplicado", "falha", "reentrega", "consumo", "http_webhooks"]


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
    janela_min = st.slider("Janela (min)", 1, 30, 5)
    if st.button("Limpar historico"):
        st.session_state.historico = []


def coletar(url: str, janela_min: int) -> list:
    """Guarda uma amostra por execucao; o historico vive na sessao."""
    amostra = {"ts": dt.datetime.now(), **ler_metricas(url)}
    historico = st.session_state.setdefault("historico", [])
    historico.append(amostra)
    limite = amostra["ts"] - dt.timedelta(minutes=janela_min)
    st.session_state.historico = [a for a in historico if a["ts"] >= limite]
    return st.session_state.historico


@st.fragment(run_every=f"{intervalo}s")
def painel():
    erro = None
    try:
        historico = coletar(url, janela_min)
    except (urllib.error.URLError, TimeoutError, OSError) as excecao:
        # App fora do ar: mantem o grafico do historico e avisa, em vez de apagar a tela.
        historico = st.session_state.get("historico", [])
        erro = f"nao consegui ler {url}: {excecao}"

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
    eventos_por_s = taxas[["sucesso", "duplicado", "falha", "reentrega"]].clip(lower=0)

    c1, c2, c3, c4 = st.columns(4)
    c1.metric("eventos/s", f"{eventos_por_s.iloc[-1].sum():.1f}")
    c2.metric("falhas/min", f"{taxas['falha'].iloc[-1] * 60:.1f}")
    c3.metric("lag agora", f"{tabela['lag_total'].iloc[-1]:.0f}")
    c4.metric("latencia max (s)", f"{tabela['latencia_max'].iloc[-1]:.3f}")

    st.subheader("Eventos por segundo, por resultado (derivado do counter)")
    st.line_chart(eventos_por_s.rename(columns={"reentrega": "reentrega tecnica"}))

    st.subheader("Lag do consumidor (gauge: soma das particoes com leitura)")
    st.line_chart(tabela[["lag_total"]])

    st.subheader("Latencia maxima do POST /webhooks (s)")
    st.line_chart(tabela[["latencia_max"]])

    st.caption(f"ultima leitura {historico[-1]['ts'].strftime('%H:%M:%S')} · "
               f"{len(historico)} amostras · janela {janela_min} min")


painel()
