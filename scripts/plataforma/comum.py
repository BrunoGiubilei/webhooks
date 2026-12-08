"""Acesso compartilhado da plataforma: API do console e metricas.

O console nao fala com o Postgres nem conhece o segredo HMAC: tudo passa pela
API Spring Boot (/api/eventos, /api/dlt, /api/simulacao, /api/webhooks). Quem
assina um webhook e o servidor, com o segredo da integracao.
"""

import base64
import datetime as dt
import json
import os
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import streamlit as st

RAIZ = Path(__file__).resolve().parents[2]  # ~/estudo/webhooks
SCRIPTS = RAIZ / "scripts"

URL_APP = os.environ.get("WEBHOOK_URL", "http://localhost:8080").rstrip("/")
API_URL = os.environ.get("WEBHOOK_API_URL", f"{URL_APP}/api").rstrip("/")

# Mesmo significado da UP Vendas: 1 pendente, 2 iniciado, 3 sucesso,
# 4 erro, 5 cancelado (aqui, duplicado de negocio).
STATUS = {
    1: "1 pendente",
    2: "2 iniciado",
    3: "3 sucesso",
    4: "4 erro",
    5: "5 cancelado/duplicado",
}


def ler_url(url: str, timeout: float = 2.0):
    """GET simples para health/metricas. Devolve (status HTTP, corpo) ou (-1, erro)."""
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resposta:
            return resposta.status, resposta.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as erro:
        return erro.code, erro.read().decode("utf-8", "replace")
    except (urllib.error.URLError, TimeoutError, OSError) as erro:
        return -1, str(erro)


def saude_app():
    return ler_url(f"{URL_APP}/actuator/health/readiness")


def metricas_app():
    return ler_url(f"{URL_APP}/actuator/prometheus")


def credenciais():
    """Usuario/senha do console: sessao do Streamlit primeiro, depois ambiente.

    O ambiente existe para smoke test e uso em terminal; a UI sempre tem sessao.
    """
    usuario = st.session_state.get("usuario") or os.environ.get("CONSOLE_USUARIO")
    senha = st.session_state.get("senha") or os.environ.get("CONSOLE_SENHA")
    return usuario, senha


def _autorizacao() -> dict:
    usuario, senha = credenciais()
    if not usuario or not senha:
        return {}
    token = base64.b64encode(f"{usuario}:{senha}".encode("utf-8")).decode("ascii")
    return {"Authorization": f"Basic {token}"}


def _decodificar(bruto: bytes):
    texto = bruto.decode("utf-8", "replace")
    if not texto:
        return None
    try:
        return json.loads(texto)
    except ValueError:
        return texto


def api(metodo: str, caminho: str, parametros=None, corpo=None):
    """Chama a API do console. Devolve (status HTTP, JSON/texto) ou (-1, erro).

    Nunca levanta excecao de rede: a pagina decide o que mostrar. Parametros
    com valor None/""/[] sao omitidos; listas viram repeticao (status=3&status=5).
    """
    url = f"{API_URL}{caminho}"
    if parametros:
        limpos = {chave: valor for chave, valor in parametros.items()
                  if valor not in (None, "", [])}
        if limpos:
            url += "?" + urllib.parse.urlencode(limpos, doseq=True)

    dados = json.dumps(corpo).encode("utf-8") if corpo is not None else None
    headers = _autorizacao()
    if dados is not None:
        headers["Content-Type"] = "application/json"
    requisicao = urllib.request.Request(url, data=dados, method=metodo, headers=headers)
    try:
        with urllib.request.urlopen(requisicao, timeout=10) as resposta:
            return resposta.status, _decodificar(resposta.read())
    except urllib.error.HTTPError as erro:
        return erro.code, _decodificar(erro.read())
    except (urllib.error.URLError, TimeoutError, OSError) as erro:
        return -1, str(erro)


def enviar_webhook(empresa: str, erp: str, evento: str, body: bytes):
    """Pede a API (autenticada) para assinar e publicar o webhook.

    O console nao conhece o segredo HMAC da integracao: quem assina e o servidor,
    com o segredo que so ele tem. Devolve (status HTTP, corpo em texto).
    """
    codigo, resposta = api("POST", "/webhooks", corpo={
        "empresa": empresa,
        "erp": erp,
        "evento": evento,
        # texto: a assinatura HMAC cobre os bytes exatos publicados no Kafka
        "body": body.decode("utf-8"),
    })
    if isinstance(resposta, (dict, list)):
        resposta = json.dumps(resposta, ensure_ascii=False)
    return codigo, resposta or ""


def formatar_json(texto):
    """Indenta JSON quando der; senao devolve o texto como veio (ex.: excecao)."""
    if not texto:
        return ""
    try:
        return json.dumps(json.loads(texto), indent=2, ensure_ascii=False)
    except (TypeError, ValueError):
        return texto


def quando(valor) -> str:
    """Data/hora (datetime do Postgres ou ISO da API) em texto curto; tolera None."""
    if hasattr(valor, "strftime"):
        return valor.strftime("%d/%m/%Y %H:%M:%S")
    if isinstance(valor, str) and valor:
        try:
            return dt.datetime.fromisoformat(valor.replace("Z", "+00:00")).strftime(
                "%d/%m/%Y %H:%M:%S")
        except ValueError:
            return valor
    return str(valor or "")
