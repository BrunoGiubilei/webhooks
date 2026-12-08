"""Usuarios do console (perfil ADMIN): criar, ativar/desativar, perfis e senha.

A senha nunca volta da API: ao criar com o campo vazio, o console gera uma e
mostra uma unica vez (depois so o hash fica no banco).
"""

import secrets

import streamlit as st

from plataforma import comum

PERFIS = ["ADMIN", "OPERADOR"]


@st.cache_data(ttl=10, show_spinner=False)
def listar():
    codigo, dados = comum.api("GET", "/usuarios")
    return dados if codigo == 200 else []


def render():
    st.title("Usuários")
    st.caption(
        "Quem entra no console. A senha é guardada como hash BCrypt; usuário "
        "desativado não autentica mais."
    )
    if "ADMIN" not in st.session_state.get("perfis", []):
        st.warning("Somente o perfil ADMIN gerencia usuários.")
        return

    if mensagem := st.session_state.pop("usuario-ok", None):
        st.success(mensagem)
    if senha := st.session_state.pop("usuario-senha", None):
        st.warning("Senha gerada: guarde agora, ela nao aparece de novo.")
        st.code(senha, language=None)

    usuarios = listar()
    if usuarios:
        st.dataframe(usuarios, hide_index=True, width="stretch")

    st.subheader("Novo usuário")
    with st.form("novo-usuario"):
        c1, c2 = st.columns(2)
        nome = c1.text_input("Usuário")
        senha = c2.text_input("Senha (vazio = gera)", value="", type="password")
        c3, c4 = st.columns(2)
        perfis = c3.multiselect("Perfis", PERFIS, default=["OPERADOR"])
        ativo = c4.checkbox("Ativo", value=True)
        criar = st.form_submit_button("Cadastrar usuário", type="primary")

    if criar:
        if not nome.strip():
            st.error("Informe o nome do usuário.")
        elif not perfis:
            st.error("Escolha ao menos um perfil.")
        else:
            senha_efetiva = senha or secrets.token_hex(8)
            codigo, resposta = comum.api("POST", "/usuarios", corpo={
                "nome": nome.strip(),
                "senha": senha_efetiva,
                "perfis": perfis,
                "ativo": ativo,
            })
            if codigo == 201:
                st.session_state["usuario-ok"] = f"usuario {resposta['nome']} criado"
                if not senha:
                    st.session_state["usuario-senha"] = senha_efetiva
                st.cache_data.clear()
                st.rerun()
            else:
                st.error(f"falha ao cadastrar: HTTP {codigo} - {resposta}")

    if not usuarios:
        return

    st.subheader("Editar")
    por_rotulo = {f"#{usuario['id']} {usuario['nome']}": usuario for usuario in usuarios}
    escolhido = st.selectbox("Usuário", list(por_rotulo), key="editar-usuario")
    usuario = por_rotulo[escolhido]
    with st.form(f"editar-usuario-{usuario['id']}"):
        c1, c2 = st.columns(2)
        ativo_novo = c1.checkbox("Ativo", value=usuario["ativo"])
        perfis_novos = c2.multiselect("Perfis", PERFIS, default=usuario["perfis"])
        nova_senha = st.text_input("Nova senha (vazio = nao muda)", value="", type="password")
        salvar = st.form_submit_button("Salvar alterações", type="primary")

    if salvar:
        corpo = {"ativo": ativo_novo, "perfis": perfis_novos}
        if nova_senha:
            corpo["senha"] = nova_senha
        codigo, resposta = comum.api("PUT", f"/usuarios/{usuario['id']}", corpo=corpo)
        if codigo == 200:
            st.session_state["usuario-ok"] = f"usuario {resposta['nome']} atualizado"
            st.cache_data.clear()
            st.rerun()
        else:
            st.error(f"falha ao atualizar: HTTP {codigo} - {resposta}")
