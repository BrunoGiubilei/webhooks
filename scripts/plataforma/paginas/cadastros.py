"""Cadastros do modelo ERP (perfil ADMIN): empresas, ERPs, eventos e depositos.

Todas as chamadas vao para /api/cadastros/...; escrita exige ADMIN no servidor.
Os formularios de edicao usam chaves com o id do registro para nao reaproveitar
o estado de outro registro no session_state do Streamlit.
"""

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=10, show_spinner=False)
def listar(recurso: str):
    codigo, dados = comum.api("GET", f"/cadastros/{recurso}")
    return dados if codigo == 200 else []


def _resultado(codigo, resposta, o_que: str):
    if codigo in (200, 201):
        st.session_state["cadastro-ok"] = f"{o_que} salvo"
        st.cache_data.clear()   # seletores de outras paginas veem o cadastro novo
        st.rerun()
    st.error(f"falha ao salvar {o_que}: HTTP {codigo} - {resposta}")


def _tabela(recurso: str):
    linhas = listar(recurso)
    if linhas:
        st.dataframe(linhas, hide_index=True, width="stretch")
    else:
        st.info("Nenhum registro cadastrado.")
    return linhas


def _campos(especificacao, valores: dict, prefixo: str) -> dict:
    """Renderiza campos a partir de (nome, tipo, rotulo) e devolve o que foi digitado."""
    saida = {}
    colunas = st.columns(2)
    for indice, (nome, tipo, rotulo) in enumerate(especificacao):
        coluna = colunas[indice % 2]
        chave = f"{prefixo}-{nome}"
        valor = valores.get(nome)
        if tipo == "texto":
            saida[nome] = coluna.text_input(rotulo, value=valor or "", key=chave)
        elif tipo == "area":
            saida[nome] = coluna.text_area(rotulo, value=valor or "", key=chave)
        elif tipo == "checkbox":
            saida[nome] = coluna.checkbox(rotulo, value=bool(valor), key=chave)
    return saida


def _editar(recurso: str, linhas, especificacao, montar_corpo, rotulo_de):
    if not linhas:
        return
    st.subheader("Editar")
    por_rotulo = {rotulo_de(linha): linha for linha in linhas}
    escolhido = st.selectbox("Registro", list(por_rotulo), key=f"sel-{recurso}")
    registro = por_rotulo[escolhido]
    with st.form(f"editar-{recurso}"):
        valores = _campos(especificacao, registro, f"ed-{recurso}-{registro['id']}")
        salvar = st.form_submit_button("Salvar alteracoes", type="primary")
    if salvar:
        codigo, resposta = comum.api(
            "PUT", f"/cadastros/{recurso}/{registro['id']}", corpo=montar_corpo(valores))
        _resultado(codigo, resposta, f"{recurso} #{registro['id']}")


# ------------------------------------------------------------------- empresas

EMPRESA = [
    ("nome", "texto", "Nome"),
    ("cnpj", "texto", "CNPJ (opcional)"),
    ("permitirEstoqueNegativo", "checkbox", "Permitir estoque negativo"),
    ("ativo", "checkbox", "Ativo"),
]


def aba_empresas():
    linhas = _tabela("empresas")
    with st.form("nova-empresa"):
        valores = _campos(EMPRESA, {}, "nova-empresa")
        criar = st.form_submit_button("Cadastrar empresa", type="primary")
    if criar:
        codigo, resposta = comum.api("POST", "/cadastros/empresas", corpo=valores)
        _resultado(codigo, resposta, "empresa")
    _editar("empresas", linhas, EMPRESA, lambda valores: valores,
            lambda linha: f"#{linha['id']} {linha['nome']}")


# ----------------------------------------------------------------------- erps

ERP = [("codigo", "texto", "Codigo"), ("nome", "texto", "Nome"), ("ativo", "checkbox", "Ativo")]


def aba_erps():
    linhas = _tabela("erps")
    with st.form("novo-erp"):
        valores = _campos(ERP, {}, "novo-erp")
        criar = st.form_submit_button("Cadastrar ERP", type="primary")
    if criar:
        codigo, resposta = comum.api("POST", "/cadastros/erps", corpo=valores)
        _resultado(codigo, resposta, "ERP")
    _editar("erps", linhas, ERP, lambda valores: valores,
            lambda linha: f"#{linha['id']} {linha['codigo']} - {linha['nome']}")


# --------------------------------------------------------------------- eventos

EVENTO = [
    ("codigo", "texto", "Codigo"),
    ("nome", "texto", "Nome"),
    ("descricao", "area", "Descricao (opcional)"),
    ("ativo", "checkbox", "Ativo"),
]


def aba_eventos():
    st.caption("O seletor de envio so mostra eventos ativos deste catalogo.")
    linhas = _tabela("eventos")
    with st.form("novo-evento"):
        valores = _campos(EVENTO, {}, "novo-evento")
        criar = st.form_submit_button("Cadastrar evento", type="primary")
    if criar:
        codigo, resposta = comum.api("POST", "/cadastros/eventos", corpo=valores)
        _resultado(codigo, resposta, "evento")
    _editar("eventos", linhas, EVENTO, lambda valores: valores,
            lambda linha: f"#{linha['id']} {linha['codigo']}")


# ------------------------------------------------------------------ depositos

DEPOSITO = [
    ("codigo", "texto", "Codigo (usado no payload ESTOQUE)"),
    ("nome", "texto", "Nome"),
    ("ativo", "checkbox", "Ativo"),
]


def aba_depositos():
    empresas = listar("empresas")
    linhas = _tabela("depositos")
    if not empresas:
        st.warning("Cadastre uma empresa antes de criar depositos.")
        return

    por_rotulo = {f"{empresa['nome']}": empresa["id"] for empresa in empresas}
    with st.form("novo-deposito"):
        empresa = st.selectbox("Empresa", list(por_rotulo))
        valores = _campos(DEPOSITO, {}, "novo-deposito")
        criar = st.form_submit_button("Cadastrar deposito", type="primary")
    if criar:
        corpo = {"empresaId": por_rotulo[empresa], **valores}
        codigo, resposta = comum.api("POST", "/cadastros/depositos", corpo=corpo)
        _resultado(codigo, resposta, "deposito")

    _editar("depositos", linhas, DEPOSITO, lambda valores: valores,
            lambda linha: f"#{linha['id']} {linha['empresa']}/{linha['codigo']} - {linha['nome']}")
    st.caption("A empresa dona do deposito nao muda depois de criado.")


def render():
    st.title("Cadastros")
    st.caption(
        "Base do modelo ERP: empresa (com a flag de estoque negativo), ERP, catalogo "
        "de eventos e depositos. Escrita so para ADMIN."
    )
    if "ADMIN" not in st.session_state.get("perfis", []):
        st.warning("Somente o perfil ADMIN gerencia cadastros.")
        return

    if mensagem := st.session_state.pop("cadastro-ok", None):
        st.success(mensagem)

    empresas, erps, eventos, depositos = st.tabs(
        ["Empresas", "ERPs", "Eventos", "Depositos"])
    with empresas:
        aba_empresas()
    with erps:
        aba_erps()
    with eventos:
        aba_eventos()
    with depositos:
        aba_depositos()
