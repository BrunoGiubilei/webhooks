"""Entrada da plataforma do cliente (fase 1).

Uso:
    ./.venv/bin/streamlit run scripts/plataforma/app.py

A navegacao usa st.navigation com paginas-callable, menos a de metricas, que
reaproveita scripts/painel.py literalmente (mesmo arquivo, sem refatorar).
"""

import sys
from pathlib import Path

import streamlit as st

# As paginas fazem `from plataforma import comum`; garante scripts/ no caminho
# mesmo quando o Streamlit e iniciado de outro diretorio.
SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

from plataforma.paginas import dados, dlt, eventos, inicio  # noqa: E402

RAIZ = SCRIPTS.parent

st.set_page_config(
    page_title="Plataforma do cliente",
    page_icon="🧭",
    layout="wide",
)

navegacao = st.navigation(
    {
        "Operação": [
            st.Page(inicio.render, title="Início", icon="🏠", url_path="inicio", default=True),
            st.Page(eventos.render, title="Gerar eventos", icon="📤", url_path="eventos"),
            st.Page(dados.render, title="Eventos recebidos", icon="🗄️", url_path="dados"),
            st.Page(dlt.render, title="DLT", icon="♻️", url_path="dlt"),
        ],
        "Observabilidade": [
            st.Page(RAIZ / "scripts" / "painel.py", title="Métricas", icon="📈", url_path="metricas"),
        ],
    }
)

navegacao.run()
