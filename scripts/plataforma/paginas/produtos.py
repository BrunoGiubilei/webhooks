"""Produtos por empresa (perfil ADMIN): o cadastro que o evento ESTOQUE resolve.

O par empresa + SKU e a identidade do produto no payload; codbarras e um
segundo caminho de busca (a API recusa barras duplicadas na mesma empresa).
"""

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=10, show_spinner=False)
def empresas():
    codigo, dados = comum.api("GET", "/cadastros/empresas")
    return dados if codigo == 200 else []


@st.cache_data(ttl=10, show_spinner=False)
def listar(empresa_id=None):
    codigo, dados = comum.api("GET", "/produtos", {"empresaId": empresa_id})
    return dados if codigo == 200 else []


def render():
    st.title("Produtos")
    st.caption(
        "Produto pertence a uma empresa; SKU e codbarras identificam no evento "
        "ESTOQUE. Sem o produto cadastrado, o evento vai para a DLT (e pode ser "
        "reprocessado depois do cadastro)."
    )
    if "ADMIN" not in st.session_state.get("perfis", []):
        st.warning("Somente o perfil ADMIN gerencia produtos.")
        return

    cadastradas = empresas()
    if not cadastradas:
        st.warning("Cadastre uma empresa antes de criar produtos.")
        return

    por_rotulo = {empresa["nome"]: empresa["id"] for empresa in cadastradas}
    filtro = st.selectbox("Filtrar por empresa", ["todas", *por_rotulo], key="filtro-produto")
    linhas = listar(None if filtro == "todas" else por_rotulo[filtro])
    if linhas:
        st.dataframe(linhas, hide_index=True, width="stretch")
    else:
        st.info("Nenhum produto cadastrado.")

    if mensagem := st.session_state.pop("produto-ok", None):
        st.success(mensagem)

    st.subheader("Novo produto")
    with st.form("novo-produto"):
        c1, c2 = st.columns(2)
        empresa = c1.selectbox("Empresa", list(por_rotulo))
        sku = c2.text_input("SKU")
        c3, c4 = st.columns(2)
        codbarras = c3.text_input("Codigo de barras (opcional)")
        nome = c4.text_input("Nome")
        c5, c6 = st.columns([1, 3])
        unidade = c5.text_input("Unidade", "UN")
        ativo = c6.checkbox("Ativo", value=True)
        criar = st.form_submit_button("Cadastrar produto", type="primary")

    if criar:
        codigo, resposta = comum.api("POST", "/produtos", corpo={
            "empresaId": por_rotulo[empresa],
            "sku": sku,
            "codbarras": codbarras or None,
            "nome": nome,
            "unidade": unidade,
            "ativo": ativo,
        })
        if codigo == 201:
            st.session_state["produto-ok"] = f"produto {resposta['sku']} cadastrado"
            st.cache_data.clear()
            st.rerun()
        else:
            st.error(f"falha ao cadastrar: HTTP {codigo} - {resposta}")

    if not linhas:
        return

    st.subheader("Editar")
    por_produto = {f"#{produto['id']} {produto['empresa']}/{produto['sku']}": produto
                   for produto in linhas}
    escolhido = st.selectbox("Produto", list(por_produto), key="editar-produto")
    produto = por_produto[escolhido]
    st.caption("Empresa e SKU sao a identidade: nao mudam (para limpar o codbarras, envie vazio).")
    with st.form(f"editar-produto-{produto['id']}"):
        c1, c2 = st.columns(2)
        nome = c1.text_input("Nome", value=produto["nome"])
        codbarras = c2.text_input("Codigo de barras", value=produto["codbarras"] or "")
        c3, c4 = st.columns([1, 3])
        unidade = c3.text_input("Unidade", value=produto["unidade"])
        ativo = c4.checkbox("Ativo", value=produto["ativo"])
        salvar = st.form_submit_button("Salvar alteracoes", type="primary")

    if salvar:
        codigo, resposta = comum.api("PUT", f"/produtos/{produto['id']}", corpo={
            "nome": nome,
            "codbarras": codbarras,
            "unidade": unidade,
            "ativo": ativo,
        })
        if codigo == 200:
            st.session_state["produto-ok"] = f"produto {resposta['sku']} atualizado"
            st.cache_data.clear()
            st.rerun()
        else:
            st.error(f"falha ao atualizar: HTTP {codigo} - {resposta}")
