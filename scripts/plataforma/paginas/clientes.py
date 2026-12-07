"""Cadastro de clientes e rotacao do segredo HMAC (perfil ADMIN)."""

import secrets

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=10, show_spinner=False)
def listar():
    return comum.api("GET", "/clientes")


def render():
    st.title("Clientes")
    st.caption(
        "Cada par empresa/ERP pode ter o proprio segredo HMAC. O valor aparece "
        "mascarado; rotacione quando precisar. Sem cliente cadastrado, vale o "
        "segredo global (`webhook.segredo`)."
    )

    if "ADMIN" not in st.session_state.get("perfis", []):
        st.warning("Somente o perfil ADMIN gerencia clientes.")
        return

    if st.button("Atualizar lista"):
        listar.clear()

    codigo, clientes = listar()
    if codigo != 200:
        st.error(f"Falha ao listar clientes: HTTP {codigo} - {clientes}")
        return

    if clientes:
        st.dataframe(clientes, hide_index=True, width="stretch")
    else:
        st.info("Nenhum cliente cadastrado: todos os webhooks usam o segredo global.")

    st.subheader("Novo cliente")
    with st.form("novo-cliente"):
        c1, c2 = st.columns(2)
        empresa = c1.text_input("Empresa", "empresaA")
        erp = c2.text_input("ERP", "PROTHEUS")
        c3, c4 = st.columns([3, 1])
        segredo = c3.text_input("Segredo HMAC", value=secrets.token_hex(16))
        ativo = c4.checkbox("Ativo", value=True)
        criar = st.form_submit_button("Cadastrar", type="primary")

    if criar:
        codigo, resposta = comum.api(
            "POST",
            "/clientes",
            corpo={"empresa": empresa, "erp": erp, "segredo": segredo, "ativo": ativo},
        )
        if codigo == 201:
            st.success(
                f"cliente {resposta['empresa']}/{resposta['erp']} cadastrado "
                f"(segredo {resposta['segredoMascarado']})"
            )
            listar.clear()
        else:
            st.error(f"Falha ao cadastrar: HTTP {codigo} - {resposta}")

    if not clientes:
        return

    st.subheader("Rotacionar segredo / ativar")
    por_rotulo = {
        f"#{cliente['id']} {cliente['empresa']}/{cliente['erp']}": cliente
        for cliente in clientes
    }
    escolhido = st.selectbox("Cliente", list(por_rotulo))
    cliente = por_rotulo[escolhido]

    c1, c2 = st.columns([3, 1])
    novo_segredo = c1.text_input("Novo segredo", value=secrets.token_hex(16))
    ativo_novo = c2.checkbox("Ativo", value=cliente["ativo"])
    if st.button("Salvar alteracoes", type="primary"):
        codigo, resposta = comum.api(
            "PUT",
            f"/clientes/{cliente['id']}",
            corpo={"segredo": novo_segredo, "ativo": ativo_novo},
        )
        if codigo == 200:
            st.success(f"cliente atualizado (segredo {resposta['segredoMascarado']})")
            listar.clear()
        else:
            st.error(f"Falha ao atualizar: HTTP {codigo} - {resposta}")
