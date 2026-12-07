"""Geracao de eventos: envio unico assinado e controle do simulador de carga."""

import json
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path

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


def parar_simulador(sim):
    if sim and sim["proc"].poll() is None:
        sim["proc"].terminate()
        try:
            sim["proc"].wait(timeout=5)
        except subprocess.TimeoutExpired:
            sim["proc"].kill()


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
    st.code(f"POST {comum.URL_APP}/webhooks\n{resultado['cabecalhos']}\n\n{resultado['body']}", language=None)
    if resultado["resposta"]:
        st.caption("resposta:")
        st.code(resultado["resposta"], language=None)


def render():
    st.title("Gerar eventos")
    st.caption(
        f"Envia para {comum.URL_APP}/webhooks assinado com HMAC-SHA256 "
        f"(segredo de `WEBHOOK_SEGREDO`, padrao `troque-isto`)."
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
    st.subheader("Simulador de carga")
    st.caption(
        "Executa `scripts/simular-carga.py` como processo filho, com os mesmos "
        "argumentos da linha de comando. A saida aparece abaixo em tempo quase real."
    )

    with st.form("simulador"):
        c1, c2, c3 = st.columns(3)
        taxa = c1.number_input("Requisicoes/s", min_value=1.0, max_value=1000.0, value=10.0, step=1.0)
        threads = c2.number_input("Threads", min_value=1, max_value=32, value=1)
        segundos = c3.number_input("Duracao (s, 0 = ate parar)", min_value=0, max_value=3600, value=60)
        c4, c5, c6 = st.columns(3)
        empresas = c4.number_input("Empresas", min_value=1, max_value=20, value=3)
        pct_falha = c5.slider("% falha", min_value=0, max_value=100, value=2)
        pct_duplicado = c6.slider("% duplicado", min_value=0, max_value=100, value=13)
        sem_falhas = st.checkbox("Sem eventos que falham", value=False)
        iniciar = st.form_submit_button("Iniciar simulador", type="primary")

    # chave diferente da do form ("simulador"): st.form tambem ocupa o session state
    sim = st.session_state.get("simulacao")
    if iniciar:
        parar_simulador(sim)
        comando = [
            sys.executable,
            str(comum.SCRIPTS / "simular-carga.py"),
            "--url", f"{comum.URL_APP}/webhooks",
            "--segredo", comum.SEGREDO,
            "--taxa", f"{taxa:g}",
            "--threads", str(int(threads)),
            "--segundos", str(int(segundos)),
            "--empresas", str(int(empresas)),
            "--pct-falha", str(int(pct_falha)),
            "--pct-duplicado", str(int(pct_duplicado)),
        ]
        if sem_falhas:
            comando.append("--sem-falhas")
        arquivo = tempfile.NamedTemporaryFile(
            prefix="simulador-", suffix=".log", delete=False, mode="w", encoding="utf-8"
        )
        proc = subprocess.Popen(
            comando,
            cwd=comum.RAIZ,
            stdout=arquivo,
            stderr=subprocess.STDOUT,
            text=True,
        )
        arquivo.close()
        st.session_state["simulacao"] = {
            "proc": proc,
            "log": Path(arquivo.name),
            "comando": comando,
            "inicio": time.time(),
            "fim_visto": False,
        }
        st.rerun()

    sim = st.session_state.get("simulacao")
    rodando = bool(sim) and sim["proc"].poll() is None

    if sim:
        if rodando:
            decorrido = time.time() - sim["inicio"]
            st.warning(f"Simulador rodando ha {decorrido:.0f}s (PID {sim['proc'].pid}).")
            if st.button("Parar simulador"):
                parar_simulador(sim)
                st.rerun()
        else:
            st.info(f"Simulador terminou (codigo {sim['proc'].returncode}).")
        with st.expander("Comando executado"):
            st.code(" ".join(sim["comando"]), language=None)

    @st.fragment(run_every=1 if rodando else None)
    def saida():
        sim = st.session_state.get("simulacao")
        if not sim:
            return
        try:
            texto = sim["log"].read_text(encoding="utf-8", errors="replace")
        except OSError:
            texto = ""
        ultimas = "\n".join(texto.splitlines()[-15:]) or "(sem saida ainda)"
        st.code(ultimas, language=None)
        if sim["proc"].poll() is not None and not sim.get("fim_visto"):
            sim["fim_visto"] = True
            st.rerun(scope="app")

    saida()

    st.caption(
        "Se fechar a aba com o simulador rodando, o processo filho continua ate "
        "terminar a duracao configurada. Clique em Parar antes de sair."
    )
