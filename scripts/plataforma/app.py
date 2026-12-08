"""Entrada da plataforma de integracao (fase 3).

Uso:
    ./.venv/bin/streamlit run scripts/plataforma/app.py

Login por HTTP Basic contra a API do console; a navegacao depende do perfil
(ADMIN ve a pagina de Integracoes). A pagina de metricas reaproveita
scripts/painel.py literalmente (mesmo arquivo, sem refatorar).
"""

import sys
from pathlib import Path

import streamlit as st

# As paginas fazem `from plataforma import comum`; garante scripts/ no caminho
# mesmo quando o Streamlit e iniciado de outro diretorio.
SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from plataforma import comum  # noqa: E402
from plataforma.paginas import (  # noqa: E402
    cadastros, clientes_finais, dados, dlt, estoque, eventos, inicio, integracoes, produtos,
    usuarios,
)

RAIZ = SCRIPTS.parent

st.set_page_config(
    page_title="Plataforma de integração",
    page_icon="🧭",
    layout="wide",
)

if not st.session_state.get("autenticado"):
    st.title("Plataforma de integração")
    st.caption("Console de operacao do receptor de webhooks.")
    with st.form("login"):
        usuario = st.text_input("Usuario")
        senha = st.text_input("Senha", type="password")
        entrar = st.form_submit_button("Entrar", type="primary")
    if entrar:
        st.session_state["usuario"] = usuario
        st.session_state["senha"] = senha
        codigo, sessao = comum.api("GET", "/sessao")
        if codigo == 200:
            st.session_state["autenticado"] = True
            st.session_state["perfis"] = sessao["perfis"]
            st.rerun()
        else:
            st.session_state.pop("senha", None)
            if codigo == 401:
                st.error("usuario ou senha invalidos")
            else:
                st.error(f"API indisponivel: HTTP {codigo} - {sessao}")
    st.stop()

perfis = st.session_state.get("perfis", [])
secoes = {
    "Operação": [
        st.Page(inicio.render, title="Início", icon="🏠", url_path="inicio", default=True),
        st.Page(eventos.render, title="Gerar eventos", icon="📤", url_path="eventos"),
        st.Page(dados.render, title="Eventos recebidos", icon="🗄️", url_path="dados"),
        st.Page(dlt.render, title="DLT", icon="♻️", url_path="dlt"),
        st.Page(estoque.render, title="Estoque", icon="📦", url_path="estoque"),
    ],
    "Observabilidade": [
        st.Page(RAIZ / "scripts" / "painel.py", title="Métricas", icon="📈", url_path="metricas"),
    ],
}
if "ADMIN" in perfis:
    secoes["Administração"] = [
        st.Page(cadastros.render, title="Cadastros", icon="🗂️", url_path="cadastros"),
        st.Page(produtos.render, title="Produtos", icon="🏷️", url_path="produtos"),
        st.Page(clientes_finais.render, title="Clientes finais", icon="🧾", url_path="clientes-finais"),
        st.Page(integracoes.render, title="Integrações", icon="🔑", url_path="integracoes"),
        st.Page(usuarios.render, title="Usuários", icon="👥", url_path="usuarios"),
    ]

navegacao = st.navigation(secoes)

with st.sidebar:
    st.divider()
    st.caption(f"**{st.session_state.get('usuario')}** · {', '.join(perfis)}")
    if st.button("Sair"):
        for chave in ("autenticado", "usuario", "senha", "perfis"):
            st.session_state.pop(chave, None)
        st.rerun()

navegacao.run()
