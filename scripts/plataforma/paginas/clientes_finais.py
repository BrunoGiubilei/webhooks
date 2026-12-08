"""Clientes finais por empresa (perfil ADMIN): o cadastro que o evento VENDAS alimenta.

O evento faz upsert pelo documento (CPF/CNPJ): documento desconhecido nasce
PROVISORIO em vez de perder a venda. Aqui o operador confere e promove para
ATIVO (ou INATIVO) e corrige o nome. `pedido.cliente` continua sendo o snapshot
textual recebido do ERP.
"""

import streamlit as st

from plataforma import comum

STATUS = ["PROVISORIO", "ATIVO", "INATIVO"]


@st.cache_data(ttl=10, show_spinner=False)
def empresas():
    codigo, dados = comum.api("GET", "/cadastros/empresas")
    return dados if codigo == 200 else []


@st.cache_data(ttl=10, show_spinner=False)
def listar(empresa_id=None):
    codigo, dados = comum.api("GET", "/clientes-finais", {"empresaId": empresa_id})
    return dados if codigo == 200 else []


def render():
    st.title("Clientes finais")
    st.caption(
        "Cliente final do pedido, por empresa. O evento VENDAS cria/reaproveita pelo "
        "documento (CPF/CNPJ) e marca PROVISORIO quando o cadastro ainda nao existia; "
        "promover para ATIVO é decisao humana. Documento invalido vai para a DLT."
    )
    if "ADMIN" not in st.session_state.get("perfis", []):
        st.warning("Somente o perfil ADMIN gerencia clientes finais.")
        return

    cadastradas = empresas()
    if not cadastradas:
        st.warning("Cadastre uma empresa antes de criar clientes finais.")
        return

    por_rotulo = {empresa["nome"]: empresa["id"] for empresa in cadastradas}
    filtro = st.selectbox("Filtrar por empresa", ["todas", *por_rotulo], key="filtro-cliente-final")
    linhas = listar(None if filtro == "todas" else por_rotulo[filtro])
    if linhas:
        st.dataframe(linhas, hide_index=True, width="stretch")
    else:
        st.info("Nenhum cliente final cadastrado.")

    if mensagem := st.session_state.pop("cliente-final-ok", None):
        st.success(mensagem)

    st.subheader("Novo cliente final")
    with st.form("novo-cliente-final"):
        c1, c2 = st.columns(2)
        empresa = c1.selectbox("Empresa", list(por_rotulo))
        documento = c2.text_input("Documento (CPF/CNPJ, pontuacao aceita)")
        c3, c4 = st.columns(2)
        nome = c3.text_input("Nome")
        externo = c4.text_input("Id no ERP (opcional)")
        status = st.selectbox("Status", STATUS, index=0)
        criar = st.form_submit_button("Cadastrar cliente final", type="primary")

    if criar:
        codigo, resposta = comum.api("POST", "/clientes-finais", corpo={
            "empresaId": por_rotulo[empresa],
            "documento": documento,
            "nome": nome,
            "clienteExternoId": externo or None,
            "status": status,
        })
        if codigo == 201:
            st.session_state["cliente-final-ok"] = (
                f"cliente final {resposta['nome']} ({resposta['documento']}) cadastrado")
            st.cache_data.clear()
            st.rerun()
        else:
            st.error(f"falha ao cadastrar: HTTP {codigo} - {resposta}")

    if not linhas:
        return

    st.subheader("Editar")
    por_cliente = {
        f"#{cliente['id']} {cliente['empresa']}/{cliente['nome']} ({cliente['status']})": cliente
        for cliente in linhas
    }
    escolhido = st.selectbox("Cliente final", list(por_cliente), key="editar-cliente-final")
    cliente = por_cliente[escolhido]
    st.caption(f"Documento {cliente['documento']} nao muda: é a identidade no upsert do evento.")
    with st.form(f"editar-cliente-final-{cliente['id']}"):
        c1, c2 = st.columns([3, 1])
        nome = c1.text_input("Nome", value=cliente["nome"])
        status = c2.selectbox("Status", STATUS, index=STATUS.index(cliente["status"]))
        salvar = st.form_submit_button("Salvar alteracoes", type="primary")

    if salvar:
        codigo, resposta = comum.api(
            "PUT", f"/clientes-finais/{cliente['id']}", corpo={"nome": nome, "status": status})
        if codigo == 200:
            st.session_state["cliente-final-ok"] = (
                f"cliente final {resposta['id']} atualizado ({resposta['status']})")
            st.cache_data.clear()
            st.rerun()
        else:
            st.error(f"falha ao atualizar: HTTP {codigo} - {resposta}")
