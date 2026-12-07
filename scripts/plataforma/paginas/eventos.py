"""Geracao de eventos: envio unico assinado e simulacao de carga pela API."""

import json
import time
import uuid

import streamlit as st

from plataforma import comum


def corpo_padrao() -> str:
    return json.dumps(
        {"pedido": str(uuid.uuid4()), "data": time.strftime("%Y-%m-%dT%H:%M:%SZ")},
        indent=2,
    )


def corpo_falha() -> str:
    # separators sem espaco: o ProcessadorWebhook procura a substring exata "falhar":true
    return json.dumps({"falhar": True, "id": str(uuid.uuid4())}, separators=(",", ":"))


def mostrar_envio(resultado):
    st.divider()
    st.subheader("Ultimo envio")
    st.code(f"X-Signature: {resultado['assinatura']}", language=None)
    if resultado["status"] == 202:
        st.success("202 - assinatura valida, evento aceito no Kafka")
    elif resultado["status"] == 401:
        st.error("401 - assinatura invalida (segredo diferente do configurado na app)")
    elif resultado["status"] == 400:
        st.error("400 - header obrigatorio ausente")
    elif resultado["status"] == -1:
        st.error(f"aplicacao fora do ar? {resultado['resposta']}")
    else:
        st.warning(f"HTTP {resultado['status']}")
    st.code(
        f"POST {comum.URL_APP}/webhooks\n{resultado['cabecalhos']}\n\n{resultado['body']}",
        language=None,
    )
    if resultado["resposta"]:
        st.caption("resposta:")
        st.code(resultado["resposta"], language=None)


def render():
    st.title("Gerar eventos")
    st.caption(
        f"Envio unico vai direto para {comum.URL_APP}/webhooks, assinado com "
        f"HMAC-SHA256 (segredo de `WEBHOOK_SEGREDO`, padrao `troque-isto`)."
    )

    st.subheader("Um webhook")
    st.session_state.setdefault("body_texto", corpo_padrao())
    c1, c2 = st.columns(2)
    if c1.button("Body de sucesso"):
        st.session_state["body_texto"] = corpo_padrao()
    if c2.button('Body de falha ("falhar":true)'):
        st.session_state["body_texto"] = corpo_falha()

    body_texto = st.text_area(
        "Body",
        key="body_texto",
        height=150,
        help='O consumidor simula falha quando o body contem "falhar":true (sem espaco).',
    )

    with st.form("enviar"):
        c1, c2, c3 = st.columns(3)
        empresa = c1.text_input("Empresa", "empresaA")
        erp = c2.text_input("ERP", "PROTHEUS")
        evento = c3.text_input("Evento", "VENDAS")
        enviar = st.form_submit_button("Assinar e enviar", type="primary")

    if enviar:
        body = body_texto.encode("utf-8")
        status, resposta = comum.enviar_webhook(empresa, erp, evento, body)
        st.session_state["ultimo_envio"] = {
            "assinatura": comum.assinar(body),
            "cabecalhos": (
                f"X-Empresa: {empresa}\nX-Erp: {erp}\nX-Evento: {evento}\n"
                f"Content-Type: application/json"
            ),
            "body": body_texto,
            "status": status,
            "resposta": resposta,
        }

    if "ultimo_envio" in st.session_state:
        mostrar_envio(st.session_state["ultimo_envio"])

    st.divider()
    st.subheader("Simulacao de carga")
    st.caption(
        "A API inicia um agendador no servidor que envia webhooks assinados para o "
        "proprio `/webhooks`: o trafego passa pelo caminho real (HMAC, Kafka, consumidor)."
    )

    with st.form("simulacao"):
        c1, c2, c3 = st.columns(3)
        taxa = c1.number_input("Requisicoes/s", min_value=1, max_value=200, value=10)
        duracao = c2.number_input("Duracao (s, 0 = ate parar)", min_value=0, max_value=3600, value=60)
        empresas = c3.number_input("Empresas", min_value=1, max_value=20, value=3)
        c4, c5 = st.columns(2)
        pct_falha = c4.slider("% falha", min_value=0, max_value=100, value=2)
        pct_duplicado = c5.slider("% duplicado", min_value=0, max_value=100, value=13)
        sem_falhas = st.checkbox("Sem eventos que falham", value=False)
        iniciar = st.form_submit_button("Iniciar simulacao", type="primary")

    if iniciar:
        codigo, resposta = comum.api(
            "POST",
            "/simulacao",
            corpo={
                "taxa": int(taxa),
                "duracaoSegundos": int(duracao),
                "empresas": int(empresas),
                "percentualFalha": int(pct_falha),
                "percentualDuplicado": int(pct_duplicado),
                "semFalhas": bool(sem_falhas),
            },
        )
        if codigo == 202:
            st.success("simulacao iniciada")
            st.rerun()
        elif codigo == 409:
            st.warning("ja existe uma simulacao rodando: pare a atual antes de iniciar outra")
        else:
            st.error(f"falha ao iniciar: HTTP {codigo} - {resposta}")

    codigo, estado = comum.api("GET", "/simulacao")
    if codigo != 200:
        st.warning(f"Nao consegui ler o estado da simulacao: HTTP {codigo} - {estado}")
        estado = None
    rodando = bool(estado and estado["rodando"])

    if estado and estado.get("parametros"):
        parametros = estado["parametros"]
        st.caption(
            f"ultima simulacao: {parametros['taxa']}/s por {parametros['duracaoSegundos']}s · "
            f"{parametros['empresas']} empresas · falha {parametros['percentualFalha']}% · "
            f"duplicado {parametros['percentualDuplicado']}%"
        )

    if rodando and st.button("Parar simulacao"):
        comum.api("DELETE", "/simulacao")
        st.rerun()

    @st.fragment(run_every=1 if rodando else None)
    def acompanhar():
        codigo, atual = comum.api("GET", "/simulacao")
        if codigo != 200:
            st.warning(f"nao consegui ler o estado da simulacao: HTTP {codigo}")
            return
        c1, c2, c3 = st.columns(3)
        c1.metric("enviados", atual["enviados"])
        c2.metric("aceitos (202)", atual["aceitos"])
        c3.metric("erros", atual["erros"])
        if atual["rodando"]:
            st.session_state["simulacao_estava_rodando"] = True
            st.caption(f"rodando desde {comum.quando(atual['inicio'])}")
        elif st.session_state.pop("simulacao_estava_rodando", False):
            st.rerun(scope="app")

    acompanhar()

    st.caption(
        "O agendador roda no servidor: fechar a aba nao para a simulacao. "
        "Use Parar (ou a duracao configurada)."
    )
