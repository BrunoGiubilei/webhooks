#!/usr/bin/env bash
# Cenarios guiados de carga/falha para observar no painel (http://localhost:8501).
#
# Uso:
#   ./scripts/cenarios.sh          # menu interativo
#   ./scripts/cenarios.sh 3        # roda direto o cenario 3
#   DURACAO=10 ./scripts/cenarios.sh 2   # encurta a carga (teste do proprio script)
#
# O script cuida de: subir kafka/postgres, subir/parar a aplicacao (com e sem
# consumidor), rodar o simulador e conferir LAG/banco/DLT no fim de cada cenario.

set -uo pipefail
cd "$(dirname "$0")/.."

URL="http://localhost:8080"
LOG="app-cenario.log"
PAINEL="http://localhost:8501"
VERDE=$'\033[32m'; AMARELO=$'\033[33m'; AZUL=$'\033[36m'; NEGRITO=$'\033[1m'; FIM=$'\033[0m'

titulo() { echo; echo "${NEGRITO}${AZUL}=== $* ===${FIM}"; }
passo()  { echo "${VERDE}-> $*${FIM}"; }
aviso()  { echo "${AMARELO}   $*${FIM}"; }
pausa()  { read -r -p "${NEGRITO}   [Enter para continuar]${FIM}" _; }

app_no_ar() { curl -sf -o /dev/null "$URL/actuator/health"; }
painel_no_ar() { curl -sf -o /dev/null "$PAINEL"; }

kafka_container() { docker ps -qf ancestor=apache/kafka:3.9.0 | head -1; }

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

simular() {
    passo "simulador: $*"
    ./scripts/simular-carga.py "$@"
}

mostrar_lag() {
    local kafka; kafka=$(kafka_container)
    [ -z "$kafka" ] && { aviso "kafka nao encontrado"; return; }
    passo "estado do consumer group:"
    docker exec "$kafka" /opt/kafka/bin/kafka-consumer-groups.sh \
        --bootstrap-server localhost:9092 --describe --group processador-webhooks 2>/dev/null \
        | awk 'NR==1 || /webhooks/ {printf "   %-22s %-8s %-6s %-6s %-6s\n", $1, $3, $4, $5, $6}'
}

mostrar_metricas() {
    passo "metricas de negocio e de consumo:"
    curl -s "$URL/actuator/prometheus" \
        | grep -E '^(webhook_eventos_total|kafka_consumer_fetch_manager_records_consumed_total)' \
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
    simular --taxa 10 --segundos "$(duracao 40)" --sem-falhas
    mostrar_metricas
    mostrar_lag
    passo "cenario 1 concluido"
}

cenario_2() {
    titulo "2. Sobrecarga (carga acima da capacidade)"
    marcar_cenario "2. Sobrecarga"
    passo "carga de 600 req/s com 16 threads por $(duracao 20)s"
    aviso "medido aqui: o consumidor acompanha ~200 req/s e comeca a atrasar perto de 600"
    aviso "no painel espere: eventos/s saturando abaixo de 600 e lag subindo em forma"
    aviso "de morro; quando a carga para, o lag volta a zero sozinho"
    iniciar_app || return 1
    verificar_painel
    simular --taxa 600 --threads 16 --segundos "$(duracao 20)" --sem-falhas
    passo "carga encerrada; observando o consumidor drenar a fila"
    for _ in 1 2 3 4 5 6; do sleep 5; mostrar_lag; done
    passo "cenario 2 concluido"
}

cenario_3() {
    titulo "3. Consumidor morto (fila crescendo com o sistema saudavel)"
    marcar_cenario "3. Consumidor morto"
    aviso "aqui o controller continua aceitando (202) e o consumidor NAO sobe:"
    aviso "no painel espere eventos/s = 0 e lag subindo; health continua UP"
    iniciar_app "--spring.kafka.listener.auto-startup=false" || return 1
    verificar_painel
    passo "conferindo que o consumidor esta desligado (nenhuma particao atribuida)"
    if grep -q "partitions assigned" "$LOG"; then
        aviso "ATENCAO: o log mostra particoes atribuidas; o consumidor pode ter subido"
    else
        passo "confirmado: sem particoes atribuidas"
    fi
    simular --taxa 20 --segundos "$(duracao 20)" --sem-falhas
    mostrar_lag
    mostrar_banco
    pausa
    passo "agora subindo a aplicacao normal: o lag deve drenar e eventos/s voltar"
    iniciar_app || return 1
    for _ in 1 2 3 4; do sleep 4; mostrar_lag; done
    mostrar_metricas
    passo "cenario 3 concluido (nada foi perdido; o banco nao duplica)"
}

cenario_4() {
    titulo "4. Falha em massa (retry bloqueante e DLT)"
    marcar_cenario "4. Falha em massa"
    passo "carga de 10 req/s por $(duracao 30)s com 40% de eventos que sempre falham"
    aviso "no painel espere: falhas/min alto e lag subindo, porque cada falha"
    aviso "segura a particao por ~3s (2 retries + backoff de 1s)"
    iniciar_app || return 1
    verificar_painel
    simular --taxa 10 --segundos "$(duracao 30)" --pct-falha 40 --pct-duplicado 0
    passo "tentativas registradas no log da aplicacao:"
    grep -c "tentativa .* falhou" "$LOG" | sed 's/^/   linhas de tentativa: /'
    mostrar_banco
    local kafka; kafka=$(kafka_container)
    if [ -n "$kafka" ]; then
        passo "mensagens na DLT (webhooks-dlt):"
        docker exec "$kafka" /opt/kafka/bin/kafka-console-consumer.sh \
            --bootstrap-server localhost:9092 --topic webhooks-dlt \
            --timeout-ms 3000 --property print.key=true 2>/dev/null | head -3 | sed 's/^/   /'
    fi
    passo "cenario 4 concluido"
}

cenario_5() {
    titulo "5. So duplicata (segunda camada de idempotencia)"
    marcar_cenario "5. So duplicata"
    passo "carga de 5 req/s por $(duracao 30)s, 100% duplicado, sem falhas"
    aviso "no painel espere: duplicado dominando, sucesso quase zerado depois"
    aviso "dos primeiros eventos; nenhuma linha nova com status 3 no banco"
    iniciar_app || return 1
    verificar_painel
    local antes; antes=$(docker compose exec -T postgres psql -U webhooks -d webhooks -tAc \
        "SELECT count(*) FROM webhook WHERE status = 3")
    simular --taxa 5 --segundos "$(duracao 30)" --pct-duplicado 100 --pct-falha 0
    local depois; depois=$(docker compose exec -T postgres psql -U webhooks -d webhooks -tAc \
        "SELECT count(*) FROM webhook WHERE status = 3")
    mostrar_metricas
    mostrar_banco
    passo "linhas com status 3 antes: $antes | depois: $depois"
    aviso "se a diferenca for pequena, o duplicado foi reconhecido e gravado como status 5"
    passo "cenario 5 concluido"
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
  2) Sobrecarga           200 req/s, ver lag subir e drenar
  3) Consumidor morto     controller aceita, consumidor parado, lag cresce
  4) Falha em massa       40% de falhas: retry, status 4 e DLT
  5) So duplicata         100% duplicado: status 5, nada de status 3 novo
  6) Situacao atual       estado do grupo, metricas e banco
  7) Restaurar ambiente   app normal no ar
  0) Sair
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
passo "fim. Para parar a aplicacao: pkill -f '[W]ebhookReceiverApplication'"
