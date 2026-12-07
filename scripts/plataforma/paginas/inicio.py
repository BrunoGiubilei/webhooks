"""Pagina inicial: saude da aplicacao e retrato do banco."""

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=5, show_spinner=False)
def retrato():
    return comum.contar_por_status(), comum.consultar(
        "SELECT id, empresa, erp, evento, status, tentativas, criado_em "
        "FROM webhook ORDER BY id DESC LIMIT 8"
    )


def render():
    st.title("Plataforma do cliente")
    st.caption(
        "Console de operacao do receptor de webhooks - fase 1 "
        "(Streamlit + Postgres, sem backend novo)."
    )

    if st.button("Atualizar dados"):
        retrato.clear()

    codigo, corpo = comum.saude_app()
    if codigo == 200:
        st.success(f"Aplicacao no ar em {comum.URL_APP} (readiness OK)")
    else:
        st.error(f"Aplicacao sem readiness em {comum.URL_APP}: HTTP {codigo} - {corpo[:200]}")

    codigo_prom, _ = comum.metricas_app()
    if codigo_prom != 200:
        st.warning(
            "Metricas indisponiveis: suba a app com o perfil local "
            "(`./mvnw spring-boot:run -Dspring-boot.run.profiles=local`) "
            "para expor /actuator/prometheus."
        )

    try:
        por_status, ultimos = retrato()
    except Exception as erro:  # conexao recusada, senha errada, tabela ausente...
        st.error(
            f"Nao consegui ler o Postgres em {comum.BANCO['host']}:{comum.BANCO['port']}: {erro}"
        )
        return

    total = sum(por_status.values())
    colunas = st.columns(len(comum.STATUS))
    for coluna, (status, rotulo) in zip(colunas, comum.STATUS.items()):
        coluna.metric(rotulo, por_status.get(status, 0))
    st.caption(
        f"{total} eventos no banco {comum.BANCO['dbname']}@"
        f"{comum.BANCO['host']}:{comum.BANCO['port']} (nada e apagado)."
    )

    st.subheader("Ultimos eventos recebidos")
    linhas = [
        dict(linha, status_nome=comum.STATUS.get(linha["status"], "?"))
        for linha in ultimos
    ]
    st.dataframe(linhas, hide_index=True, width="stretch")
