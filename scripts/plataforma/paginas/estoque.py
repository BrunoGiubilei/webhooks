"""Estoque: saldo materializado por produto/deposito e historico do ledger."""

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=10, show_spinner=False)
def empresas():
    codigo, dados = comum.api("GET", "/cadastros/empresas")
    return dados if codigo == 200 else []


@st.cache_data(ttl=10, show_spinner=False)
def saldos(empresa_id=None):
    codigo, dados = comum.api("GET", "/estoque", {"empresaId": empresa_id})
    return dados if codigo == 200 else []


@st.cache_data(ttl=10, show_spinner=False)
def movimentacoes(empresa_id=None, produto_id=None, limite=100):
    codigo, dados = comum.api("GET", "/estoque/movimentacoes", {
        "empresaId": empresa_id, "produtoId": produto_id, "limite": limite})
    return dados if codigo == 200 else []


@st.cache_data(ttl=10, show_spinner=False)
def produtos(empresa_id=None):
    codigo, dados = comum.api("GET", "/produtos", {"empresaId": empresa_id})
    return dados if codigo == 200 else []


def render():
    st.title("Estoque")
    st.caption(
        "Saldo atual e historico de movimentacoes. O saldo e o cache consistente; "
        "cada linha do historico explica como ele mudou (saldo anterior -> novo)."
    )

    cadastradas = empresas()
    por_rotulo = {"todas": None, **{empresa["nome"]: empresa["id"] for empresa in cadastradas}}
    filtro = st.selectbox("Empresa", list(por_rotulo), key="estoque-empresa")
    empresa_id = por_rotulo[filtro]

    st.subheader("Saldo")
    linhas = saldos(empresa_id)
    if linhas:
        st.dataframe(linhas, hide_index=True, width="stretch")
    else:
        st.info("Nenhum saldo ainda: o primeiro evento ESTOQUE cria a linha.")

    st.subheader("Movimentacoes")
    produtos_da_empresa = produtos(empresa_id)
    opcoes_produto = {"todos": None, **{
        f"{produto['sku']} - {produto['nome']}": produto["id"]
        for produto in produtos_da_empresa
    }}
    c1, c2 = st.columns(2)
    produto = c1.selectbox("Produto", list(opcoes_produto), key="estoque-produto")
    limite = c2.selectbox("Limite", [50, 100, 500], index=1, key="estoque-limite")

    historico = movimentacoes(empresa_id, opcoes_produto[produto], limite)
    if historico:
        st.dataframe(historico, hide_index=True, width="stretch")
    else:
        st.info("Nenhuma movimentacao com esses filtros.")
