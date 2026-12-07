"""Consulta da tabela webhook: filtros, lista e detalhe do evento."""

import json

import streamlit as st

from plataforma import comum

# Nomes de coluna usados em SQL montado por f-string. Sao fixos no codigo:
# nenhum valor digitado pelo usuario vira identificador; valores vao por %s.
COLUNAS_FILTRO = ("empresa", "erp", "evento")


@st.cache_data(ttl=10, show_spinner=False)
def opcoes(coluna: str):
    assert coluna in COLUNAS_FILTRO
    linhas = comum.consultar(
        f"SELECT DISTINCT {coluna} FROM webhook WHERE {coluna} IS NOT NULL ORDER BY {coluna}"
    )
    return [linha[coluna] for linha in linhas]


def montar_filtro(status, empresa, erp, evento, texto):
    condicoes = ["true"]
    parametros = []
    if status:
        marcadores = ", ".join(["%s"] * len(status))
        condicoes.append(f"status IN ({marcadores})")
        parametros.extend(status)
    for coluna, valor in zip(COLUNAS_FILTRO, (empresa, erp, evento)):
        if valor:
            condicoes.append(f"{coluna} = %s")
            parametros.append(valor)
    if texto:
        condicoes.append("(request ILIKE %s OR response ILIKE %s)")
        parametros.extend([f"%{texto}%", f"%{texto}%"])
    return " AND ".join(condicoes), parametros


def mostrar_campo(titulo: str, texto: str, aberto: bool = False):
    with st.expander(titulo, expanded=aberto):
        if not texto:
            st.caption("(vazio)")
            return
        try:
            st.json(json.loads(texto))
        except (TypeError, ValueError):
            st.code(texto, language=None)


def render():
    st.title("Eventos recebidos")
    st.caption(
        "Leitura direta da tabela `webhook`: status 1-5, request/response originais "
        "e a posicao no Kafka. Nada e apagado pelo sistema."
    )

    status = st.multiselect("Status", list(comum.STATUS), format_func=comum.STATUS.get)
    c1, c2, c3 = st.columns(3)
    empresa = c1.selectbox("Empresa", ["todas", *opcoes("empresa")])
    erp = c2.selectbox("ERP", ["todos", *opcoes("erp")])
    evento = c3.selectbox("Evento", ["todos", *opcoes("evento")])
    texto = st.text_input("Busca no request/response", placeholder="ex.: pedido, falha simulada...")
    limite = st.selectbox("Limite de linhas", [50, 100, 500], index=1)

    where, parametros = montar_filtro(
        status,
        None if empresa == "todas" else empresa,
        None if erp == "todos" else erp,
        None if evento == "todos" else evento,
        texto.strip() or None,
    )

    try:
        total = comum.consultar(f"SELECT count(*) AS total FROM webhook WHERE {where}", parametros)[0]["total"]
        linhas = comum.consultar(
            f"""
            SELECT id, empresa, erp, evento, status, tentativas,
                   kafka_particao, kafka_offset, criado_em, left(request, 120) AS request
            FROM webhook
            WHERE {where}
            ORDER BY id DESC
            LIMIT %s
            """,
            [*parametros, limite],
        )
    except Exception as erro:
        st.error(f"Falha na consulta ao Postgres: {erro}")
        return

    st.caption(f"mostrando {len(linhas)} de {total} eventos")
    if not linhas:
        st.info("Nenhum evento com esses filtros.")
        return

    tabela = [
        dict(linha, status_nome=comum.STATUS.get(linha["status"], "?"))
        for linha in linhas
    ]
    st.dataframe(tabela, hide_index=True, width="stretch")

    por_id = {linha["id"]: linha for linha in linhas}
    escolhido = st.selectbox(
        "Detalhe do evento",
        list(por_id),
        format_func=lambda i: (
            f"#{i} - {por_id[i]['empresa']}/{por_id[i]['evento']} "
            f"({comum.STATUS.get(por_id[i]['status'], '?')})"
        ),
    )
    evento_completo = comum.consultar("SELECT * FROM webhook WHERE id = %s", [escolhido])[0]

    st.subheader(f"Evento #{evento_completo['id']}")
    c1, c2, c3, c4 = st.columns(4)
    c1.metric("status", comum.STATUS.get(evento_completo["status"], "?"))
    c2.metric("tentativas", evento_completo["tentativas"])
    c3.metric("particao", evento_completo["kafka_particao"])
    c4.metric("offset", evento_completo["kafka_offset"])

    st.dataframe(
        [
            {
                "empresa": evento_completo["empresa"],
                "erp": evento_completo["erp"],
                "evento": evento_completo["evento"],
                "hash_body": evento_completo["hash_body"],
                "agendado_para": comum.quando(evento_completo["agendado_para"]),
                "criado_em": comum.quando(evento_completo["criado_em"]),
                "atualizado_em": comum.quando(evento_completo["atualizado_em"]),
            }
        ],
        hide_index=True,
        width="stretch",
    )

    mostrar_campo("request (o body que chegou)", evento_completo["request"], aberto=True)
    mostrar_campo("response (ok ou a excecao)", evento_completo["response"])
