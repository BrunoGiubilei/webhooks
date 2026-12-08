"""Cadastro de integracoes e rotacao do segredo HMAC (perfil ADMIN).

Uma integracao e o par empresa/ERP que se conecta a plataforma, com o proprio
segredo. Empresa e ERP vem dos cadastros (FK da V2). O segredo e gerado pela API
quando o campo vai vazio e aparece UMA vez na resposta: depois so a versao
mascarada.
"""

import secrets

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=10, show_spinner=False)
def listar():
    return comum.api("GET", "/integracoes")


@st.cache_data(ttl=10, show_spinner=False)
def cadastros(recurso: str):
    codigo, dados = comum.api("GET", f"/cadastros/{recurso}")
    return dados if codigo == 200 else []


def render():
    st.title("Integrações")
    st.caption(
        "Cada par empresa/ERP pode ter o proprio segredo HMAC. O valor aparece "
        "mascarado; ao cadastrar, ele e mostrado uma unica vez. Sem integracao "
        "cadastrada, vale o segredo global (`webhook.segredo`)."
    )

    if "ADMIN" not in st.session_state.get("perfis", []):
        st.warning("Somente o perfil ADMIN gerencia integracoes.")
        return

    if st.button("Atualizar lista"):
        st.cache_data.clear()

    codigo, integracoes = listar()
    if codigo != 200:
        st.error(f"Falha ao listar integracoes: HTTP {codigo} - {integracoes}")
        return

    if integracoes:
        st.dataframe(integracoes, hide_index=True, width="stretch")
    else:
        st.info("Nenhuma integracao cadastrada: todos os webhooks usam o segredo global.")

    st.subheader("Nova integracao")
    empresas = [empresa["nome"] for empresa in cadastros("empresas")]
    erps = [erp["codigo"] for erp in cadastros("erps")]
    if not empresas or not erps:
        st.warning("Cadastre ao menos uma empresa e um ERP na pagina Cadastros.")
    else:
        with st.form("nova-integracao"):
            c1, c2 = st.columns(2)
            empresa = c1.selectbox("Empresa", empresas)
            erp = c2.selectbox("ERP", erps)
            c3, c4 = st.columns([3, 1])
            segredo = c3.text_input("Segredo HMAC (vazio = a API gera)", value="")
            ativo = c4.checkbox("Ativo", value=True)
            criar = st.form_submit_button("Cadastrar", type="primary")

        if criar:
            codigo, resposta = comum.api(
                "POST",
                "/integracoes",
                corpo={
                    "empresa": empresa,
                    "erp": erp,
                    "segredo": segredo or None,
                    "ativo": ativo,
                },
            )
            if codigo == 201:
                integracao = resposta["integracao"]
                st.success(
                    f"integracao {integracao['empresa']}/{integracao['erp']} cadastrada"
                )
                st.warning("Guarde o segredo agora: ele nao aparece de novo.")
                st.code(resposta["segredo"], language=None)
                st.cache_data.clear()
            else:
                st.error(f"Falha ao cadastrar: HTTP {codigo} - {resposta}")

    if not integracoes:
        return

    st.subheader("Rotacionar segredo / ativar")
    por_rotulo = {
        f"#{integracao['id']} {integracao['empresa']}/{integracao['erp']}": integracao
        for integracao in integracoes
    }
    escolhido = st.selectbox("Integracao", list(por_rotulo))
    integracao = por_rotulo[escolhido]

    c1, c2 = st.columns([3, 1])
    ativo_novo = c2.checkbox("Ativo", value=integracao["ativo"], key=f"ativo-{integracao['id']}")
    rotacionar = st.checkbox("Rotacionar segredo agora")
    novo_segredo = ""
    if rotacionar:
        if st.button("Gerar segredo aleatorio"):
            st.session_state["novo-segredo"] = secrets.token_hex(16)
        # setdefault antes do widget: o valor nao muda a cada rerun
        st.session_state.setdefault("novo-segredo", secrets.token_hex(16))
        novo_segredo = st.text_input("Novo segredo", key="novo-segredo")
        st.caption("Copie antes de salvar: depois so a versao mascarada aparece.")

    if st.button("Salvar alteracoes", type="primary"):
        corpo = {"ativo": ativo_novo}
        if rotacionar:
            if not novo_segredo:
                st.error("Preencha o novo segredo (ou desmarque a rotacao).")
                return
            corpo["segredo"] = novo_segredo
        codigo, resposta = comum.api("PUT", f"/integracoes/{integracao['id']}", corpo=corpo)
        if codigo == 200:
            st.success(f"integracao atualizada (segredo {resposta['segredoMascarado']})")
            st.session_state.pop("novo-segredo", None)
            st.cache_data.clear()
        else:
            st.error(f"Falha ao atualizar: HTTP {codigo} - {resposta}")
