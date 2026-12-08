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


def corpo_estoque() -> str:
    """Exemplo do contrato ESTOQUE (produto/deposito precisam existir na empresa)."""
    return json.dumps(
        {
            "sku": "QM-500",
            "deposito": "01",
            "tipo": "ENTRADA",
            "quantidade": 12,
            "motivo": "COMPRA",
            "documento": "NF-1234",
        },
        indent=2,
    )


def corpo_produtos() -> str:
    """O ERP cadastra/atualiza o produto (upsert por empresa + sku)."""
    return json.dumps(
        {
            "sku": "QM-500",
            "codbarras": "7891234567890",
            "nome": "Queijo Minas 500g",
            "unidade": "UN",
            "ativo": True,
        },
        indent=2,
    )


def corpo_nota_fiscal() -> str:
    """Entrada de estoque dos itens da nota (produtos ja cadastrados)."""
    return json.dumps(
        {
            "numero": "NF-1234",
            "deposito": "01",
            "itens": [
                {"sku": "QM-500", "quantidade": 10},
                {"sku": "QM-500", "quantidade": 2},
            ],
        },
        indent=2,
    )


def corpo_vendas() -> str:
    """Pedido de venda: grava pedido/itens e baixa o estoque (numero unico)."""
    return json.dumps(
        {
            "numero": f"P-{uuid.uuid4().hex[:8]}",
            "cliente": "Cliente de estudo",
            "clienteDocumento": "529.982.247-25",
            "deposito": "01",
            "itens": [{"sku": "QM-500", "quantidade": 2}],
        },
        indent=2,
    )


EVENTO_PADRAO = "VENDAS"


@st.cache_data(ttl=10, show_spinner=False)
def opcoes_da_api():
    """Pares empresa/ERP cadastrados e eventos ja vistos, pela API do console.

    Devolve ([], [], erro) quando a API nao responde: a pagina cai em campos
    livres em vez de ficar inutilizavel.
    """
    codigo, dados = comum.api("GET", "/eventos/opcoes")
    if codigo != 200:
        return [], [], f"HTTP {codigo} - {dados}"
    return dados.get("integracoes", []), dados["eventos"], None


def campos_do_envio():
    """Empresa/ERP do cadastro de integracoes e evento do catalogo ativo (travado)."""
    integracoes, eventos, erro = opcoes_da_api()
    if erro:
        st.warning(
            f"API do console indisponivel ({erro}): Empresa, ERP e Evento ficam livres."
        )

    c1, c2, c3 = st.columns(3)
    if integracoes:
        empresas = sorted({integracao["empresa"] for integracao in integracoes})
        empresa = c1.selectbox("Empresa", empresas, key="envio_empresa")
        erps = sorted(
            integracao["erp"]
            for integracao in integracoes
            if integracao["empresa"] == empresa
        )
        erp = c2.selectbox("ERP", erps, key="envio_erp")
    else:
        empresa = c1.text_input("Empresa", "empresaA", key="envio_empresa_livre")
        erp = c2.text_input("ERP", "PROTHEUS", key="envio_erp_livre")

    eventos = eventos or [EVENTO_PADRAO]
    evento = c3.selectbox(
        "Evento",
        eventos,
        index=eventos.index(EVENTO_PADRAO) if EVENTO_PADRAO in eventos else 0,
        key="envio_evento",
        help="Travado no catalogo ativo: crie ou reative o evento na pagina Cadastros.",
    )
    return empresa, erp, evento


def mostrar_envio(resultado):
    st.divider()
    st.subheader("Ultimo envio")
    if resultado["status"] == 202:
        st.success("202 - evento aceito no Kafka (a API assinou com o segredo da integração)")
    elif resultado["status"] == 401:
        st.error("401 - nao autenticado no console (confira usuario/senha)")
    elif resultado["status"] == 404:
        st.error("404 - empresa/ERP sem integração cadastrada (webhook.exigir-integracao)")
    elif resultado["status"] == 400:
        st.error("400 - pedido invalido (campo obrigatorio vazio)")
    elif resultado["status"] == 422:
        st.error("422 - contrato incompleto (ex.: VENDAS sem clienteDocumento no modo estrito)")
    elif resultado["status"] == -1:
        st.error(f"aplicacao fora do ar? {resultado['resposta']}")
    else:
        st.warning(f"HTTP {resultado['status']}")
    st.code(resultado["requisicao"], language=None)
    if resultado["resposta"]:
        st.caption("resposta:")
        st.code(resultado["resposta"], language=None)


def render():
    st.title("Gerar eventos")
    st.caption(
        "O envio vai para a API do console, que resolve o segredo da integração, "
        "assina com HMAC-SHA256 e publica no Kafka. O console nunca ve o segredo."
    )

    st.subheader("Um webhook")
    st.session_state.setdefault("body_texto", corpo_padrao())
    c1, c2, c3 = st.columns(3)
    if c1.button("Body de sucesso"):
        st.session_state["body_texto"] = corpo_padrao()
    if c2.button('Body de falha ("falhar":true)'):
        st.session_state["body_texto"] = corpo_falha()
    if c3.button("Body de estoque"):
        st.session_state["body_texto"] = corpo_estoque()
    c4, c5, c6 = st.columns(3)
    if c4.button("Body de produtos"):
        st.session_state["body_texto"] = corpo_produtos()
    if c5.button("Body de nota fiscal"):
        st.session_state["body_texto"] = corpo_nota_fiscal()
    if c6.button("Body de vendas"):
        st.session_state["body_texto"] = corpo_vendas()

    body_texto = st.text_area(
        "Body",
        key="body_texto",
        height=150,
        help='O consumidor simula falha quando o body contem "falhar":true (sem espaco).',
    )

    # Fora de st.form de proposito: dentro do form o Streamlit so atualiza os
    # widgets no submit, e a lista de ERPs depende da empresa escolhida.
    empresa, erp, evento = campos_do_envio()
    enviar = st.button("Assinar e enviar", type="primary")

    if enviar:
        body = body_texto.encode("utf-8")
        status, resposta = comum.enviar_webhook(empresa, erp, evento, body)
        st.session_state["ultimo_envio"] = {
            "requisicao": (
                f"POST {comum.API_URL}/webhooks\n"
                f"Authorization: Basic <credenciais do console>\n"
                f"Content-Type: application/json\n\n"
                + json.dumps(
                    {"empresa": empresa, "erp": erp, "evento": evento, "body": body_texto},
                    indent=2,
                    ensure_ascii=False,
                )
            ),
            "status": status,
            "resposta": resposta,
        }

    if "ultimo_envio" in st.session_state:
        mostrar_envio(st.session_state["ultimo_envio"])

    st.divider()
    st.subheader("Simulacao de carga")
    st.caption(
        "A API inicia um agendador no servidor que gera eventos e os publica pelo "
        "mesmo ServicoRecebimento do receptor (resolve o segredo da integração, "
        "assina e manda no Kafka)."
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
