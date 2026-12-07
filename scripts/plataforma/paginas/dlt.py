"""Operacao da DLT: listar mensagens e republicar uma na origem."""

import json

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=5, show_spinner=False)
def listar_dlt(limite: int):
    return comum.api("GET", "/dlt", {"limite": limite})


def render():
    st.title("DLT (dead letter topic)")
    st.caption(
        "`webhooks-dlt`: mensagens que esgotaram as tentativas. Reprocessar republica "
        "o body na origem (`webhooks`); a mensagem original continua na DLT "
        "(Kafka nao apaga mensagem)."
    )

    limite = st.selectbox("Limite", [20, 50, 100], index=1)
    if st.button("Atualizar DLT"):
        listar_dlt.clear()

    codigo, mensagens = listar_dlt(limite)
    if codigo != 200:
        st.error(f"Falha ao consultar a DLT: HTTP {codigo} - {mensagens}")
        return
    if not mensagens:
        st.info("DLT vazia.")
        return

    st.dataframe(
        [
            {
                "id": mensagem["id"],
                "particao": mensagem["particao"],
                "offset": mensagem["offset"],
                "chave": mensagem["chave"],
                "quando": comum.quando(mensagem["timestamp"]),
            }
            for mensagem in mensagens
        ],
        hide_index=True,
        width="stretch",
    )

    escolhido = st.selectbox("Mensagem", [mensagem["id"] for mensagem in mensagens])
    mensagem = next(m for m in mensagens if m["id"] == escolhido)
    st.caption(f"chave original: `{mensagem['chave']}` · id `{mensagem['id']}`")

    try:
        st.json(json.loads(mensagem["body"]))
    except (TypeError, ValueError):
        st.code(mensagem["body"] or "(vazio)", language=None)

    with st.expander("headers da DLT (origem e excecao)"):
        st.json(mensagem["headers"])

    if "ADMIN" not in st.session_state.get("perfis", []):
        st.caption("Reprocessar exige o perfil ADMIN.")
        return

    if st.button("Reprocessar na origem", type="primary"):
        codigo, resultado = comum.api("POST", f"/dlt/{escolhido}/reprocessar")
        if codigo == 202:
            st.success(
                f"publicado em {resultado['topico']} particao "
                f"{resultado['particao']} offset {resultado['offset']}"
            )
            listar_dlt.clear()
        else:
            st.error(f"Falha ao reprocessar: HTTP {codigo} - {resultado}")
