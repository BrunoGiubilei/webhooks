"""Consulta de eventos: filtros, lista e detalhe, tudo pela API do console."""

import json

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=10, show_spinner=False)
def opcoes():
    codigo, dados = comum.api("GET", "/eventos/opcoes")
    if codigo != 200:
        return [], [], []
    return dados["empresas"], dados["erps"], dados["eventos"]


def mostrar_campo(titulo: str, texto: str, aberto: bool = False):
    with st.expander(titulo, expanded=aberto):
        if not texto:
            st.caption("(vazio)")
            return
        try:
            st.json(json.loads(texto))
        except (TypeError, ValueError):
            st.code(texto, language=None)


def render():
    st.title("Eventos recebidos")
    st.caption(
        "Leitura pela API (`/api/eventos`): status 1-5, request/response originais "
        "e a posicao no Kafka. Nada e apagado pelo sistema."
    )

    status = st.multiselect("Status", list(comum.STATUS), format_func=comum.STATUS.get)
    empresas, erps, eventos = opcoes()
    c1, c2, c3 = st.columns(3)
    empresa = c1.selectbox("Empresa", ["todas", *empresas])
    erp = c2.selectbox("ERP", ["todos", *erps])
    evento = c3.selectbox("Evento", ["todos", *eventos])
    texto = st.text_input("Busca no request/response", placeholder="ex.: pedido, falha simulada...")
    limite = st.selectbox("Limite de linhas", [50, 100, 500], index=1)

    codigo, resposta = comum.api(
        "GET",
        "/eventos",
        {
            "status": status,
            "empresa": None if empresa == "todas" else empresa,
            "erp": None if erp == "todos" else erp,
            "evento": None if evento == "todos" else evento,
            "texto": texto.strip() or None,
            "limite": limite,
        },
    )
    if codigo != 200:
        st.error(f"Falha ao consultar a API do console: HTTP {codigo} - {resposta}")
        return

    linhas = resposta["itens"]
    st.caption(f"mostrando {len(linhas)} de {resposta['total']} eventos")
    if not linhas:
        st.info("Nenhum evento com esses filtros.")
        return

    tabela = [
        dict(item, status_nome=comum.STATUS.get(item["status"], "?"))
        for item in linhas
    ]
    st.dataframe(tabela, hide_index=True, width="stretch")

    por_id = {item["id"]: item for item in linhas}
    escolhido = st.selectbox(
        "Detalhe do evento",
        list(por_id),
        format_func=lambda i: (
            f"#{i} - {por_id[i]['empresa']}/{por_id[i]['evento']} "
            f"({comum.STATUS.get(por_id[i]['status'], '?')})"
        ),
    )
    codigo, evento_completo = comum.api("GET", f"/eventos/{escolhido}")
    if codigo != 200:
        st.error(f"Falha ao carregar o evento {escolhido}: HTTP {codigo} - {evento_completo}")
        return

    st.subheader(f"Evento #{evento_completo['id']}")
    c1, c2, c3, c4 = st.columns(4)
    c1.metric("status", comum.STATUS.get(evento_completo["status"], "?"))
    c2.metric("tentativas", evento_completo["tentativas"])
    c3.metric("particao", evento_completo["kafkaParticao"])
    c4.metric("offset", evento_completo["kafkaOffset"])

    st.dataframe(
        [
            {
                "empresa": evento_completo["empresa"],
                "erp": evento_completo["erp"],
                "evento": evento_completo["evento"],
                "hash_body": evento_completo["hashBody"],
                "agendado_para": comum.quando(evento_completo["agendadoPara"]),
                "criado_em": comum.quando(evento_completo["criadoEm"]),
                "atualizado_em": comum.quando(evento_completo["atualizadoEm"]),
            }
        ],
        hide_index=True,
        width="stretch",
    )

    mostrar_campo("request (o body que chegou)", evento_completo["request"], aberto=True)
    mostrar_campo("response (resumo ou erro classificado)", evento_completo["response"])
