"""Acesso compartilhado da plataforma: Postgres, HMAC e HTTP.

A fase 1 nao tem backend proprio: o console le o mesmo Postgres da aplicacao
de webhooks, assina com o mesmo segredo HMAC e chama o mesmo POST /webhooks.
Os defaults batem com o docker-compose.yml e o application.yml (estudo local);
tudo pode ser trocado por variavel de ambiente.
"""

import hashlib
import hmac
import json
import os
import urllib.error
import urllib.request
from contextlib import contextmanager
from pathlib import Path

import psycopg
from psycopg.rows import dict_row

RAIZ = Path(__file__).resolve().parents[2]  # ~/estudo/webhooks
SCRIPTS = RAIZ / "scripts"

BANCO = {
    "host": os.environ.get("WEBHOOK_DB_HOST", "localhost"),
    "port": int(os.environ.get("WEBHOOK_DB_PORT", "5433")),
    "dbname": os.environ.get("WEBHOOK_DB_NAME", "webhooks"),
    "user": os.environ.get("WEBHOOK_DB_USER", "webhooks"),
    "password": os.environ.get("WEBHOOK_DB_PASSWORD", "webhooks"),
}
URL_APP = os.environ.get("WEBHOOK_URL", "http://localhost:8080").rstrip("/")
SEGREDO = os.environ.get("WEBHOOK_SEGREDO", "troque-isto")

# Mesmo significado da UP Vendas: 1 pendente, 2 iniciado, 3 sucesso,
# 4 erro, 5 cancelado (aqui, duplicado de negocio).
STATUS = {
    1: "1 pendente",
    2: "2 iniciado",
    3: "3 sucesso",
    4: "4 erro",
    5: "5 cancelado/duplicado",
}


@contextmanager
def conexao():
    """Conexao nova por consulta: barato no Postgres local e nao guarda socket velho."""
    with psycopg.connect(**BANCO, connect_timeout=3) as conn:
        yield conn


def consultar(sql: str, parametros=()):
    """Executa um SELECT e devolve lista de dicionarios (uma linha = um dict)."""
    with conexao() as conn, conn.cursor(row_factory=dict_row) as cur:
        cur.execute(sql, parametros)
        return cur.fetchall()


def contar_por_status() -> dict:
    linhas = consultar(
        "SELECT status, count(*) AS total FROM webhook GROUP BY status ORDER BY status"
    )
    return {linha["status"]: linha["total"] for linha in linhas}


def assinar(body: bytes) -> str:
    """HMAC-SHA256 hex do body, igual ao WebhookController."""
    return hmac.new(SEGREDO.encode("utf-8"), body, hashlib.sha256).hexdigest()


def enviar_webhook(empresa: str, erp: str, evento: str, body: bytes):
    """POST assinado em /webhooks. Devolve (status HTTP, corpo) ou (-1, erro)."""
    requisicao = urllib.request.Request(
        f"{URL_APP}/webhooks",
        data=body,
        method="POST",
        headers={
            "Content-Type": "application/json",
            "X-Signature": assinar(body),
            "X-Empresa": empresa,
            "X-Erp": erp,
            "X-Evento": evento,
        },
    )
    try:
        with urllib.request.urlopen(requisicao, timeout=5) as resposta:
            return resposta.status, resposta.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as erro:
        return erro.code, erro.read().decode("utf-8", "replace")
    except (urllib.error.URLError, TimeoutError, OSError) as erro:
        return -1, f"aplicacao fora do ar? {erro}"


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


def formatar_json(texto):
    """Indenta JSON quando der; senao devolve o texto como veio (ex.: excecao)."""
    if not texto:
        return ""
    try:
        return json.dumps(json.loads(texto), indent=2, ensure_ascii=False)
    except (TypeError, ValueError):
        return texto


def quando(valor) -> str:
    """Data/hora do Postgres (datetime) em texto curto; tolera None."""
    return valor.strftime("%d/%m/%Y %H:%M:%S") if hasattr(valor, "strftime") else str(valor or "")
