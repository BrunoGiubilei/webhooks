#!/usr/bin/env bash
# Cenarios guiados de carga/falha para observar no painel (http://localhost:8501).
#
# Uso:
#   ./scripts/cenarios.sh          # menu interativo
#   ./scripts/cenarios.sh 3        # roda direto o cenario 3
#   DURACAO=10 ./scripts/cenarios.sh 2   # encurta a carga (teste do proprio script)
#
# O script cuida de: subir kafka/postgres, subir/parar a aplicacao (com e sem
# consumidor), rodar o simulador, conferir LAG/banco/DLT no fim de cada cenario
# e VALIDAR o que cada cenario promete (OK/FALHOU). Sai com codigo 1 se alguma
# conferencia falhar.

set -uo pipefail
cd "$(dirname "$0")/.."

URL="http://localhost:8080"
LOG="app-cenario.log"
PAINEL="http://localhost:8501"
VERDE=$'\033[32m'; AMARELO=$'\033[33m'; VERMELHO=$'\033[31m'
AZUL=$'\033[36m'; NEGRITO=$'\033[1m'; FIM=$'\033[0m'
FALHAS=0
LAG_MAX=0

titulo() { echo; echo "${NEGRITO}${AZUL}=== $* ===${FIM}"; }
passo()  { echo "${VERDE}-> $*${FIM}"; }
aviso()  { echo "${AMARELO}   $*${FIM}"; }
pausa()  { read -r -p "${NEGRITO}   [Enter para continuar]${FIM}" _; }

app_no_ar() { curl -sf -o /dev/null "$URL/actuator/health"; }
painel_no_ar() { curl -sf -o /dev/null "$PAINEL"; }

kafka_container() { docker ps -qf ancestor=apache/kafka:3.9.0 | head -1; }

# ------------------------------------------------------- leituras de estado

# lag do consumer group medido no broker (log-end-offset - offset commitado)
lag_broker() {
    local kafka valor
    kafka=$(kafka_container)
    [ -z "$kafka" ] && { echo 0; return; }
    valor=$(docker exec "$kafka" /opt/kafka/bin/kafka-consumer-groups.sh \
        --bootstrap-server localhost:9092 --describe --group processador-webhooks 2>/dev/null \
        | awk '$2 == "webhooks" {soma += $6} END {print soma + 0}')
    echo "${valor:-0}"
}

# lag como a aplicacao publica (webhook_lag_broker_mensagens)
lag_metrica() {
    local valor
    valor=$(curl -s "$URL/actuator/prometheus" \
        | awk '/^webhook_lag_broker_mensagens/ {print int($NF); exit}')
    echo "${valor:-0}"
}

contar_status() { # contar_status 3
    local valor
    valor=$(docker compose exec -T postgres psql -U webhooks -d webhooks -tAc \
        "SELECT count(*) FROM webhook WHERE status = $1" 2>/dev/null | tr -d '[:space:]')
    echo "${valor:-0}"
}

contar_dlt() {
    local kafka valor
    kafka=$(kafka_container)
    [ -z "$kafka" ] && { echo 0; return; }
    # --property print.key=true garante uma linha por mensagem (key\tvalue)
    valor=$(docker exec "$kafka" /opt/kafka/bin/kafka-console-consumer.sh \
        --bootstrap-server localhost:9092 --topic webhooks-dlt \
        --from-beginning --timeout-ms 5000 \
        --property print.key=true 2>/dev/null | grep -c '^')
    echo "${valor:-0}"
}

metrica_resultado() { # metrica_resultado falha
    local valor
    valor=$(curl -s "$URL/actuator/prometheus" \
        | awk -v alvo="resultado=\"$1\"" \
            '/^webhook_eventos_total/ && index($0, alvo) {print int($NF); exit}')
    echo "${valor:-0}"
}

# ------------------------------------------------------- infra e aplicacao

esperar_app() {
    local limite=${1:-90}
    passo "aguardando a aplicacao subir (ate ${limite}s, log em $LOG)"
    for _ in $(seq 1 $((limite / 2))); do
        if app_no_ar; then echo; passo "aplicacao no ar"; return 0; fi
        sleep 2; echo -n "."
    done
    echo; aviso "aplicacao nao subiu; veja: tail -30 $LOG"
    return 1
}

parar_app() {
    if pgrep -f "[W]ebhookReceiverApplication" > /dev/null; then
        passo "parando a aplicacao (controller e consumidor)"
        pkill -f "[W]ebhookReceiverApplication"
        for _ in $(seq 1 20); do app_no_ar || break; sleep 1; done
    else
        aviso "aplicacao ja estava parada"
    fi
}

# iniciar_app [argumentos extras do spring-boot]
iniciar_app() {
    parar_app
    passo "subindo a aplicacao (perfil local)${1:+ com: $1}"
    nohup ./mvnw -q spring-boot:run -Dspring-boot.run.profiles=local \
        ${1:+-Dspring-boot.run.arguments="$1"} > "$LOG" 2>&1 &
    disown
    esperar_app
}

garantir_infra() {
    if ! docker compose ps --format '{{.Service}} {{.Status}}' 2>/dev/null | grep -q "kafka.*Up"; then
        passo "subindo kafka e postgres"
        docker compose up -d > /dev/null
        sleep 8
    fi
}

verificar_painel() {
    if painel_no_ar; then
        passo "painel respondendo em $PAINEL"
    else
        aviso "o painel nao esta no ar. Em outro terminal rode:"
        aviso "  ./.venv/bin/streamlit run scripts/painel.py"
    fi
}

# ------------------------------------------------------- simulacao e conferencia

# Roda o simulador em background e amostra o lag do broker a cada 0.5 s.
# O maximo fica em LAG_MAX (global) para as conferencias do cenario.
# Ao final, faz uma leitura extra para capturar lag residual.
simular_medindo_lag() {
    LAG_MAX=0
    passo "simulador: $*"
    ./scripts/simular-carga.py "$@" &
    local pid=$!
    while kill -0 "$pid" 2>/dev/null; do
        local atual
        atual=$(lag_broker)
        if [ "${atual:-0}" -gt "$LAG_MAX" ]; then LAG_MAX=$atual; fi
        sleep 0.5
    done
    wait "$pid" || aviso "simulador terminou com erro"
    # Leitura final apos o simulador terminar (pode haver lag residual)
    local lag_final
    lag_final=$(lag_broker)
    if [ "${lag_final:-0}" -gt "$LAG_MAX" ]; then LAG_MAX=$lag_final; fi
    passo "lag maximo durante a carga: $LAG_MAX mensagens (medido no broker)"
}

drenar_lag() { # drenar_lag [tentativas de 5s]
    local limite=${1:-60} atual
    for _ in $(seq 1 "$limite"); do
        atual=$(lag_broker)
        if [ "${atual:-0}" -eq 0 ]; then
            passo "lag drenou para 0"
            return 0
        fi
        passo "lag agora: $atual mensagens"
        sleep 5
    done
    aviso "lag nao chegou a 0 em $((limite * 5))s"
    return 1
}

# conferir "descricao" valor operador esperado  (ex.: conferir "..." 216 -gt 0)
conferir() {
    local descricao=$1
    shift
    if [ "$@" ]; then
        echo "   ${VERDE}OK${FIM}      $descricao"
    else
        echo "   ${VERMELHO}FALHOU${FIM}  $descricao  (condicao: $*)"
        FALHAS=$((FALHAS + 1))
    fi
}

resumo_cenario() {
    echo
    if [ "$FALHAS" -eq 0 ]; then
        passo "conferencias: todas passaram"
    else
        echo "${VERMELHO}${NEGRITO}   conferencias: $FALHAS falharam${FIM}"
    fi
}

# ------------------------------------------------------- saidas de apoio

mostrar_lag() {
    local kafka; kafka=$(kafka_container)
    [ -z "$kafka" ] && { aviso "kafka nao encontrado"; return; }
    passo "estado do consumer group:"
    docker exec "$kafka" /opt/kafka/bin/kafka-consumer-groups.sh \
        --bootstrap-server localhost:9092 --describe --group processador-webhooks 2>/dev/null \
        | awk 'NR==1 || /webhooks/ {printf "   %-22s %-8s %-6s %-6s %-6s\n", $1, $3, $4, $5, $6}'
    echo "   ${NEGRITO}lag total: $(lag_broker) mensagens${FIM}"
}

mostrar_metricas() {
    passo "metricas de negocio, de lag e de estado:"
    curl -s "$URL/actuator/prometheus" \
        | grep -E '^(webhook_eventos_total|webhook_lag_broker_mensagens|webhook_status|kafka_consumer_fetch_manager_records_consumed_total)' \
        | sed -E 's/(client_id|kafka_version|spring_id)="[^"]*",?//g; s/[{][}]//; s/\{$/}/; s/^/   /' \
        || aviso "endpoint indisponivel (app parada?)"
}

mostrar_banco() {
    passo "contagem por status no banco:"
    docker compose exec -T postgres psql -U webhooks -d webhooks \
        -c "SELECT status, count(*) FROM webhook GROUP BY status ORDER BY status" 2>/dev/null \
        | sed 's/^/   /'
}

duracao() { echo "${DURACAO:-$1}"; }

marcar_cenario() {
    # o painel observa o mtime deste arquivo e zera o historico
    echo "$*" > app-cenario.marco
}

# ---------------------------------------------------------------- cenarios

cenario_1() {
    titulo "1. Linha de base (carga que o consumidor acompanha)"
    marcar_cenario "1. Linha de base"
    passo "carga de 10 req/s por $(duracao 40)s, sem eventos que falham"
    aviso "no painel espere: eventos/s perto de 10, sucesso dominando,"
    aviso "duplicado em degraus (13%), lag = 0, latencia em milissegundos"
    iniciar_app || return 1
    verificar_painel

    local antes3 antes5
    antes3=$(contar_status 3); antes5=$(contar_status 5)

    simular_medindo_lag --taxa 10 --segundos "$(duracao 40)" --sem-falhas
    sleep 2
    mostrar_metricas
    mostrar_lag

    conferir "app publica webhook_lag_broker_mensagens" \
        "$(curl -s "$URL/actuator/prometheus" | grep -c '^webhook_lag_broker_mensagens')" -eq 1
    # 10 req/s com fetch.max.wait.ms=500 chega em lotes: o lag medido a cada
    # 0,5 s oscila entre 0 e ~10 mesmo com o consumidor em dia. O teste e
    # "nao acumulou", nao "nunca passou de zero".
    conferir "lag maximo durante a carga ficou baixo (< 50): $LAG_MAX" "$LAG_MAX" -lt 50
    conferir "lag drenou para 0" "$(lag_broker)" -eq 0
    conferir "status 3 cresceu (eventos novos processados)" "$(contar_status 3)" -gt "$antes3"
    conferir "status 5 cresceu (duplicados registrados)" "$(contar_status 5)" -gt "$antes5"
    resumo_cenario
}

cenario_2() {
    titulo "2. Sobrecarga (carga acima da capacidade)"
    marcar_cenario "2. Sobrecarga"
    passo "carga de 600 req/s com 16 threads por $(duracao 20)s"
    aviso "medido aqui: o consumidor acompanha ~200 req/s e comeca a atrasar perto de 600"
    aviso "no painel espere: eventos/s saturando abaixo de 600 e lag broker subindo"
    aviso "em forma de morro; quando a carga para, o lag volta a zero sozinho"
    iniciar_app || return 1
    verificar_painel

    simular_medindo_lag --taxa 600 --threads 16 --segundos "$(duracao 20)" --sem-falhas
    passo "carga encerrada; drenando a fila (consumidor faz ~200/s)"
    drenar_lag 60

    conferir "lag subiu acima de 0 durante a sobrecarga: max=$LAG_MAX" "$LAG_MAX" -gt 0
    conferir "lag voltou a 0 depois da carga" "$(lag_broker)" -eq 0
    resumo_cenario
}

cenario_3() {
    titulo "3. Consumidor morto (fila crescendo com o sistema saudavel)"
    marcar_cenario "3. Consumidor morto"
    aviso "aqui o controller continua aceitando (202) e o consumidor NAO sobe:"
    aviso "no painel espere eventos/s = 0 e lag broker subindo; health continua UP"
    iniciar_app "--spring.kafka.listener.auto-startup=false" || return 1
    verificar_painel

    passo "conferindo que o consumidor esta desligado (nenhuma particao atribuida)"
    if grep -q "partitions assigned" "$LOG"; then
        aviso "ATENCAO: o log mostra particoes atribuidas; o consumidor pode ter subido"
    else
        passo "confirmado: sem particoes atribuidas"
    fi

    local antes3
    antes3=$(contar_status 3)

    simular_medindo_lag --taxa 20 --segundos "$(duracao 20)" --sem-falhas
    local lag_parado; lag_parado=$(lag_broker)
    mostrar_lag
    mostrar_banco

    conferir "consumidor parado: lag cresceu ($lag_parado mensagens)" "$lag_parado" -gt 0
    conferir "banco nao ganhou linhas com o consumidor parado" "$(contar_status 3)" -eq "$antes3"
    pausa

    passo "agora subindo a aplicacao normal: o lag deve drenar e eventos/s voltar"
    iniciar_app || return 1
    drenar_lag 24
    mostrar_metricas

    conferir "lag drenou para 0 depois de subir normal" "$(lag_broker)" -eq 0
    conferir "banco processou a fila (status 3 cresceu)" "$(contar_status 3)" -gt "$antes3"
    resumo_cenario
}

cenario_4() {
    titulo "4. Falha em massa (retry bloqueante e DLT)"
    marcar_cenario "4. Falha em massa"
    passo "carga de 10 req/s por $(duracao 15)s com 20% de eventos que sempre falham"
    aviso "no painel espere: falhas/min alto e lag broker subindo, porque cada falha"
    aviso "segura a particao por ~3s (2 retries + backoff de 1s). O lag do CLIENTE"
    aviso "pode ficar em 0: ele congela durante o retry. Olhe o lag do broker."
    iniciar_app || return 1
    verificar_painel

    local antes4 antes_dlt falhas_antes
    antes4=$(contar_status 4)
    antes_dlt=$(contar_dlt)
    falhas_antes=$(metrica_resultado falha)

    simular_medindo_lag --taxa 10 --segundos "$(duracao 15)" --pct-falha 20 --pct-duplicado 0
    # Mediçao imediata apos a carga (antes de drenar) para confirmar que houve lag
    local lag_pos_carga
    lag_pos_carga=$(lag_broker)
    passo "lag logo apos a carga (antes de drenar): $lag_pos_carga mensagens"
    passo "carga encerrada; drenando o retry (cada falha custa ~3s)"
    drenar_lag 60
    sleep 6   # deixa o gauge webhook_status coletar

    local depois4 depois_dlt falhas_depois delta4 delta_dlt delta_falhas
    depois4=$(contar_status 4)
    depois_dlt=$(contar_dlt)
    falhas_depois=$(metrica_resultado falha)
    delta4=$((depois4 - antes4))
    delta_dlt=$((depois_dlt - antes_dlt))
    delta_falhas=$((falhas_depois - falhas_antes))

    passo "tentativas registradas no log: $(grep -c 'tentativa .* falhou' "$LOG" 2>/dev/null)"
    mostrar_banco
    mostrar_metricas

    local kafka; kafka=$(kafka_container)
    if [ -n "$kafka" ]; then
        passo "ultimas mensagens da DLT (webhooks-dlt):"
        docker exec "$kafka" /opt/kafka/bin/kafka-console-consumer.sh \
            --bootstrap-server localhost:9092 --topic webhooks-dlt \
            --from-beginning --timeout-ms 2000 2>/dev/null | tail -2 | sed 's/^/   /'
    fi

    conferir "lag subiu durante as falhas (retry bloqueante): max=$LAG_MAX (pos-carga=$lag_pos_carga)" "$LAG_MAX" -gt 0
    conferir "status 4 cresceu no banco: +$delta4" "$delta4" -gt 0
    conferir "DLT ganhou mensagens: +$delta_dlt" "$delta_dlt" -gt 0
    conferir "counter de falha cresceu: +$delta_falhas" "$delta_falhas" -gt 0
    # Permite diferença de 1 por race condition entre métrica e banco.
    # Valor absoluto: o banco pode ter MAIS linhas que o counter (nunca menos).
    local diff_falhas=$((delta_falhas - delta4))
    conferir "counter de falha ($delta_falhas) ~= linhas status 4 ($delta4) [diff<=1]" \
        "${diff_falhas#-}" -le 1
    conferir "log registrou tentativas" \
        "$(grep -c 'tentativa .* falhou' "$LOG" 2>/dev/null)" -gt 0
    resumo_cenario
}

cenario_5() {
    titulo "5. So duplicata (segunda camada de idempotencia)"
    marcar_cenario "5. So duplicata"
    passo "carga de 5 req/s por $(duracao 30)s, 100% duplicado, sem falhas"
    aviso "no painel espere: duplicado dominando, sucesso quase zerado depois"
    aviso "dos primeiros eventos; nenhuma linha nova com status 3 no banco"
    iniciar_app || return 1
    verificar_painel

    local antes3 antes5
    antes3=$(contar_status 3); antes5=$(contar_status 5)

    simular_medindo_lag --taxa 5 --segundos "$(duracao 30)" --pct-duplicado 100 --pct-falha 0
    drenar_lag 24
    sleep 6

    local delta3 delta5
    delta3=$(( $(contar_status 3) - antes3 ))
    delta5=$(( $(contar_status 5) - antes5 ))
    mostrar_metricas
    mostrar_banco
    passo "delta status 3: $delta3 | delta status 5: $delta5"

    conferir "quase nenhuma linha nova com status 3 (delta <= 2): $delta3" "$delta3" -le 2
    conferir "duplicatas viraram status 5 (delta > 0): $delta5" "$delta5" -gt 0
    resumo_cenario
}

situacao_atual() {
    titulo "Situacao atual"
    if app_no_ar; then passo "aplicacao no ar"; else aviso "aplicacao parada"; fi
    if painel_no_ar; then passo "painel no ar em $PAINEL"; else aviso "painel parado"; fi
    docker compose ps --format '   {{.Service}}: {{.Status}}'
    mostrar_lag
    if app_no_ar; then mostrar_metricas; fi
    mostrar_banco
}

restaurar() {
    titulo "Restaurar ambiente"
    garantir_infra
    iniciar_app
    verificar_painel
    passo "ambiente pronto: app com consumidor no ar, kafka e postgres de pe"
}

menu() {
    cat <<EOF

${NEGRITO}Cenarios de carga para observar no painel ($PAINEL)${FIM}
  1) Linha de base         10 req/s, sem falhas
  2) Sobrecarga           600 req/s, ver lag subir e drenar
  3) Consumidor morto     controller aceita, consumidor parado, lag cresce
  4) Falha em massa       20% de falhas a 10 req/s: retry, status 4 e DLT
  5) So duplicata         100% duplicado: status 5, nada de status 3 novo
  6) Situacao atual       estado do grupo, metricas e banco
  7) Restaurar ambiente   app normal no ar
  0) Sair

Cada cenario termina com conferencias OK/FALHOU do que ele prometeu.
EOF
}

# ---------------------------------------------------------------- entrada

opcao="${1:-}"
if [ -z "$opcao" ]; then
    while true; do
        menu
        read -r -p "Escolha um cenario: " opcao
        case "$opcao" in
            [1-7]) break ;;
            0) exit 0 ;;
            *) aviso "opcao invalida" ;;
        esac
    done
fi

garantir_infra

case "$opcao" in
    1) cenario_1 ;;
    2) cenario_2 ;;
    3) cenario_3 ;;
    4) cenario_4 ;;
    5) cenario_5 ;;
    6) situacao_atual ;;
    7) restaurar ;;
    0) exit 0 ;;
    *) aviso "cenario desconhecido: $opcao"; exit 1 ;;
esac

echo
if [ "$FALHAS" -gt 0 ]; then
    echo "${VERMELHO}${NEGRITO}$FALHAS conferencia(s) falharam.${FIM}"
    exit 1
fi
passo "fim. Todas as conferencias passaram."
passo "Para parar a aplicacao: pkill -f '[W]ebhookReceiverApplication'"
