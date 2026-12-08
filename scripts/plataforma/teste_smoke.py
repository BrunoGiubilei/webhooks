#!/usr/bin/env python3
"""Smoke test da plataforma sem navegador, usando streamlit.testing.v1.AppTest.

Uso:
    ./.venv/bin/python scripts/plataforma/teste_smoke.py

Precisa do Postgres no ar para as paginas que consultam o banco. A pagina de
metricas (painel.py reaproveitado) tolera a app fora do ar: ela mostra erro em
vez de estourar excecao.
"""

import os
import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

# Sem sessao do Streamlit, o console le as credenciais do ambiente (defaults de
# estudo do application.yml). A UI de login sobrescreve via session_state.
os.environ.setdefault("CONSOLE_USUARIO", "admin")
os.environ.setdefault("CONSOLE_SENHA", "admin123")

from streamlit.testing.v1 import AppTest  # noqa: E402

PAGINAS = ("inicio", "eventos", "dados", "dlt", "integracoes", "clientes_finais", "cadastros", "produtos", "estoque", "usuarios")


def testar_pagina(nome: str):
    codigo = (
        "import sys\n"
        f"sys.path.insert(0, {str(SCRIPTS)!r})\n"
        "import streamlit as st\n"
        "st.session_state.setdefault('perfis', ['ADMIN', 'OPERADOR'])\n"
        f"from plataforma.paginas import {nome}\n"
        f"{nome}.render()\n"
    )
    at = AppTest.from_string(codigo, default_timeout=20)
    at.run()
    if at.exception:
        return False, f"{nome}: {at.exception[0].value}"
    return True, f"{nome}: OK ({len(at.main)} elementos)"


def testar_metricas():
    at = AppTest.from_file(str(SCRIPTS / "painel.py"), default_timeout=20)
    at.run()
    if at.exception:
        return False, f"metricas: {at.exception[0].value}"
    return True, "metricas: OK (painel.py reaproveitado)"


def testar_app():
    """Entrada real: st.navigation + st.Page apontando para painel.py fora da pasta."""
    at = AppTest.from_file(str(SCRIPTS / "plataforma" / "app.py"), default_timeout=20)
    at.run()
    if at.exception:
        return False, f"app: {at.exception[0].value}"
    return True, "app: OK (navegacao e pagina inicial)"


def main() -> int:
    resultados = [testar_pagina(nome) for nome in PAGINAS]
    resultados.append(testar_metricas())
    resultados.append(testar_app())
    for ok, mensagem in resultados:
        print(("OK     " if ok else "FALHOU ") + mensagem)
    return 0 if all(ok for ok, _ in resultados) else 1


if __name__ == "__main__":
    sys.exit(main())
