"""Pagina inicial: saude da aplicacao e retrato do banco (via API do console)."""

import streamlit as st

from plataforma import comum


@st.cache_data(ttl=5, show_spinner=False)
def retrato():
    status_resumo, resumo = comum.api("GET", "/eventos/resumo")
    status_lista, lista = comum.api("GET", "/eventos", {"limite": 8})
    return status_resumo, resumo, status_lista, lista


def render():
    st.title("Plataforma de integração")
    st.caption(
        "Console de operacao do receptor de webhooks - fase 2 "
        "(Streamlit + API Spring Boot, sem acesso direto ao banco)."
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

    status_resumo, resumo, status_lista, lista = retrato()
    if status_resumo != 200:
        st.error(
            f"API do console indisponivel em {comum.API_URL}: "
            f"HTTP {status_resumo} - {resumo}"
        )
        return

    por_status = {int(chave): valor for chave, valor in resumo["porStatus"].items()}
    colunas = st.columns(len(comum.STATUS))
    for coluna, (status, rotulo) in zip(colunas, comum.STATUS.items()):
        coluna.metric(rotulo, por_status.get(status, 0))
    st.caption(f"{resumo['total']} eventos no banco (nada e apagado).")

    st.subheader("Ultimos eventos recebidos")
    if status_lista != 200:
        st.warning(f"Nao consegui listar os eventos: HTTP {status_lista} - {lista}")
        return
    linhas = [
        dict(item, status_nome=comum.STATUS.get(item["status"], "?"))
        for item in lista["itens"]
    ]
    st.dataframe(linhas, hide_index=True, width="stretch")
