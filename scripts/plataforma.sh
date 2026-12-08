#!/usr/bin/env bash
# Sobe/desce o ambiente de estudo da plataforma de webhooks.
#
# Uso:
#   ./scripts/plataforma.sh subir            # k3d (se existir) ou app local
#   ./scripts/plataforma.sh subir --local    # forca Spring Boot local (perfil local)
#   ./scripts/plataforma.sh subir --cluster  # forca app no k3d
#   ./scripts/plataforma.sh parar            # derruba console, app e infra
#   ./scripts/plataforma.sh status           # o que esta no ar + links
#
# PIDs e logs ficam em .run/ (ignorado pelo git).
set -uo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"
RUN="$RAIZ/.run"
mkdir -p "$RUN"

if [ -t 1 ]; then
  VERDE=$'\033[32m'; VERMELHO=$'\033[31m'; AMARELO=$'\033[33m'
  AZUL=$'\033[34m'; NEGRITO=$'\033[1m'; FIM=$'\033[0m'
else
  VERDE=""; VERMELHO=""; AMARELO=""; AZUL=""; NEGRITO=""; FIM=""
fi

passo()   { echo; echo "${AZUL}${NEGRITO}[$1]${FIM} $2"; }
ok()      { echo "  ${VERDE}OK${FIM}     $*"; }
aviso()   { echo "  ${AMARELO}AVISO${FIM}  $*"; }
falha()   { echo "  ${VERMELHO}FALHOU${FIM} $*"; }
link()    { echo "  ${NEGRITO}$1${FIM} $2"; }

tem_contexto_k3d() { kubectl config get-contexts -o name 2>/dev/null | grep -qx "k3d-webhooks"; }

rodando() { [ -f "$1" ] && kill -0 "$(cat "$1")" 2>/dev/null; }

iniciar_fundo() { # nome comando...
  local nome=$1; shift
  nohup "$@" > "$RUN/$nome.log" 2>&1 &
  echo $! > "$RUN/$nome.pid"
  ok "$nome iniciado (PID $(cat "$RUN/$nome.pid")) - log .run/$nome.log"
}

parar_pid() { # nome
  local nome=$1 pid
  if rodando "$RUN/$nome.pid"; then
    pid="$(cat "$RUN/$nome.pid")"
    kill "$pid" 2>/dev/null || true
    for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.5; done
    kill -9 "$pid" 2>/dev/null || true
    ok "$nome parado"
  else
    aviso "$nome nao estava rodando"
  fi
  rm -f "$RUN/$nome.pid"
}

porta_aberta() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

esperar_porta() { # porta segundos
  for _ in $(seq 1 "$2"); do porta_aberta "$1" && return 0; sleep 1; done
  return 1
}

esperar_http() { # url segundos
  for _ in $(seq 1 "$2"); do
    curl -sf --max-time 1 "$1" >/dev/null 2>&1 && return 0
    sleep 1
  done
  return 1
}

modo_padrao() { tem_contexto_k3d && echo cluster || echo local; }

mostrar_links() {
  local modo=$1
  echo
  echo "${NEGRITO}Links${FIM}"
  link "Console Streamlit ...." "http://localhost:8501"
  link "Saude da API ........." "http://localhost:8080/actuator/health"
  link "Metricas Prometheus .." "http://localhost:8080/actuator/prometheus"
  link "Receptor (POST) ......" "http://localhost:8080/webhooks"
  link "Postgres ............." "localhost:5433 (banco/usuario/senha: webhooks)"
  link "Kafka ................" "localhost:9092"
  echo
  echo "${NEGRITO}Login do console${FIM}: admin/admin123 (ADMIN) ou operador/operador123 (OPERADOR)"
  echo "${NEGRITO}Modo${FIM}: $modo   ${NEGRITO}Logs${FIM}: .run/"
}

reparar_no_k3d() {
  # No NotReady logo apos reboot quase sempre e certificado do kubelet gerado
  # com o relogio adiantado (RTC em TZ local ate o NTP corrigir). Se for isso,
  # apaga os certificados do kubelet e reinicia o no; o k3s os regenera.
  local pronto
  pronto="$(kubectl get node k3d-webhooks-server-0 -o jsonpath='{.status.conditions[?(@.type=="Ready")].status}' 2>/dev/null)"
  [ "$pronto" = "True" ] && return 0

  local achou
  achou="$(docker logs --since 1h k3d-webhooks-server-0 2>&1 | grep -c 'not yet valid' || true)"
  if [ "${achou:-0}" -gt 0 ]; then
    if [ "$(timedatectl show -p NTPSynchronized --value 2>/dev/null)" != "yes" ]; then
      falha "relogio ainda nao sincronizado (NTP); aguarde alguns segundos e rode de novo"
      return 1
    fi
    if [ "${PLATAFORMA_REPARO:-}" = "1" ]; then
      falha "reparo dos certificados ja tentado e o no continua NotReady"
      return 1
    fi
    aviso "certificados do kubelet gerados com o relogio adiantado no boot: reparando o no..."
    docker exec k3d-webhooks-server-0 rm -f \
      /var/lib/rancher/k3s/agent/client-kubelet.crt \
      /var/lib/rancher/k3s/agent/serving-kubelet.crt
    docker restart k3d-webhooks-server-0 >/dev/null
    for _ in $(seq 1 90); do
      [ "$(kubectl get node k3d-webhooks-server-0 -o jsonpath='{.status.conditions[?(@.type=="Ready")].status}' 2>/dev/null)" = "True" ] && break
      sleep 2
    done
    aviso "para nao repetir: sudo timedatectl set-local-rtc 0 (RTC em UTC)"
    export PLATAFORMA_REPARO=1
    exec "$0" subir --cluster
  fi

  falha "no do k3d NotReady. Receita (ver HANDOFF.md):"
  echo "    1) confira o relogio: date -u && timedatectl"
  echo "    2) se o log do no falar 'certificate ... not yet valid':"
  echo "       docker exec k3d-webhooks-server-0 rm -f /var/lib/rancher/k3s/agent/client-kubelet.crt /var/lib/rancher/k3s/agent/serving-kubelet.crt"
  echo "    3) docker restart k3d-webhooks-server-0"
  return 1
}

subir() {
  local modo=$1

  passo 1/5 "Infraestrutura: Kafka + Postgres"
  if docker compose up -d; then ok "containers no ar"; else falha "docker compose up"; return 1; fi
  if esperar_porta 5433 30 && esperar_porta 9092 60; then
    ok "Postgres (5433) e Kafka (9092) respondendo"
  else
    falha "infra nao respondeu"; docker compose ps; return 1
  fi

  passo 2/5 "Aplicacao Spring Boot (modo $modo)"
  local jar imagem
  if [ "$modo" = cluster ]; then
    if rodando "$RUN/app.pid"; then parar_pid app; fi
    kubectl config use-context k3d-webhooks >/dev/null
    reparar_no_k3d || return 1
    kubectl scale deployment/webhook-receiver --replicas=1 >/dev/null
    if ! kubectl rollout status deployment/webhook-receiver --timeout=120s; then
      aviso "rollout falhou; diagnosticando..."
      local no_pronto
      no_pronto="$(kubectl get node k3d-webhooks-server-0 -o jsonpath='{.status.conditions[?(@.type=="Ready")].status}' 2>/dev/null)"
      if [ "$no_pronto" != "True" ]; then
        falha "no do k3d ficou NotReady durante o rollout (relogio/certificado? ver HANDOFF.md)"
        return 1
      fi
      imagem="$(kubectl get deployment webhook-receiver -o jsonpath='{.spec.template.spec.containers[0].image}')"
      local espera
      espera="$(kubectl get pods -l app=webhook-receiver -o jsonpath='{.items[0].status.containerStatuses[0].state.waiting.reason}' 2>/dev/null)"
      if echo "$espera" | grep -qE 'ErrImagePull|ImagePullBackOff'; then
        if docker image inspect "$imagem" >/dev/null 2>&1; then
          aviso "imagem $imagem sumiu do no (reboot): reimportando..."
          k3d image import "$imagem" -c webhooks
          kubectl delete pod -l app=webhook-receiver
          if ! kubectl rollout status deployment/webhook-receiver --timeout=120s; then
            falha "rollout continua falhando"; return 1
          fi
        else
          falha "imagem $imagem nao existe no host: docker build -t $imagem ."
          return 1
        fi
      else
        falha "pod nao ficou pronto (motivo: ${espera:-desconhecido})"
        kubectl get pods -l app=webhook-receiver
        kubectl describe pod -l app=webhook-receiver | tail -20
        return 1
      fi
    fi
    ok "pod pronto no k3d"
    if ! rodando "$RUN/port-forward.pid"; then
      iniciar_fundo port-forward kubectl port-forward svc/webhook-receiver 8080:80
    else
      aviso "port-forward ja rodando"
    fi
  else
    if rodando "$RUN/port-forward.pid"; then parar_pid port-forward; fi
    if tem_contexto_k3d; then
      kubectl scale deployment/webhook-receiver --replicas=0 >/dev/null 2>&1 || true
      aviso "deployment do k3d escalado para 0 (evita dois consumidores no mesmo grupo)"
    fi
    if rodando "$RUN/app.pid"; then
      aviso "app local ja rodando"
    else
      if ! ./mvnw -q -DskipTests package; then falha "maven package"; return 1; fi
      jar="$(ls target/webhook-receiver-*.jar 2>/dev/null | head -1)"
      if [ -z "$jar" ]; then falha "jar nao encontrado"; return 1; fi
      iniciar_fundo app java -jar "$jar" --spring.profiles.active=local
    fi
  fi
  if esperar_http http://localhost:8080/actuator/health/readiness 90; then
    ok "API respondendo na 8080"
  else
    falha "API nao respondeu na 8080"; tail -20 "$RUN/port-forward.log" 2>/dev/null; tail -20 "$RUN/app.log" 2>/dev/null; return 1
  fi

  passo 3/5 "Console Streamlit"
  if [ ! -x .venv/bin/streamlit ]; then
    falha "venv sem streamlit: python3 -m venv .venv && ./.venv/bin/pip install -r scripts/plataforma/requirements.txt"
    return 1
  fi
  if rodando "$RUN/streamlit.pid"; then
    aviso "console ja rodando (PID $(cat "$RUN/streamlit.pid"))"
  else
    iniciar_fundo streamlit ./.venv/bin/streamlit run scripts/plataforma/app.py \
      --server.headless true --server.port 8501
  fi
  if esperar_http http://localhost:8501 45; then ok "console respondendo na 8501"; else falha "console nao respondeu"; tail -20 "$RUN/streamlit.log"; return 1; fi

  passo 4/5 "Checagem rapida da API"
  local codigo
  codigo="$(curl -s -o /dev/null -w '%{http_code}' -u admin:admin123 http://localhost:8080/api/eventos/resumo)"
  if [ "$codigo" = 200 ]; then ok "GET /api/eventos/resumo com admin: 200"; else aviso "API respondeu $codigo (esperado 200)"; fi

  passo 5/5 "Pronto"
  mostrar_links "$modo"
}

parar() {
  passo 1/4 "Console Streamlit"
  parar_pid streamlit

  passo 2/4 "Aplicacao / port-forward"
  parar_pid port-forward
  parar_pid app
  if tem_contexto_k3d; then
    kubectl scale deployment/webhook-receiver --replicas=0 >/dev/null 2>&1 \
      && ok "deployment do k3d escalado para 0" \
      || aviso "nao consegui escalar o deployment (cluster fora?)"
  else
    aviso "contexto k3d-webhooks nao existe"
  fi

  passo 3/4 "Infraestrutura (Kafka + Postgres)"
  if docker compose stop; then ok "containers parados (volumes preservados)"; else falha "docker compose stop"; fi

  passo 4/4 "Tudo parado"
  echo "  Para subir de novo: ./scripts/plataforma.sh subir"
}

mostrar_status() {
  local codigo
  echo "${NEGRITO}Infraestrutura${FIM}"
  docker compose ps 2>/dev/null || echo "  docker indisponivel"
  echo
  codigo="$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://localhost:8080/actuator/health/readiness)"
  echo "${NEGRITO}Aplicacao (8080)${FIM}: $([ "$codigo" = 000 ] && echo 'fora do ar' || echo "HTTP $codigo")"
  codigo="$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://localhost:8501)"
  echo "${NEGRITO}Console Streamlit (8501)${FIM}: $([ "$codigo" = 000 ] && echo 'fora do ar' || echo "HTTP $codigo")"
  echo
  echo "${NEGRITO}Processos gerenciados pelo script${FIM}"
  for nome in streamlit port-forward app; do
    if rodando "$RUN/$nome.pid"; then echo "  $nome: rodando (PID $(cat "$RUN/$nome.pid"))"; else echo "  $nome: parado"; fi
  done
  echo
  link "Console:" "http://localhost:8501"
  link "API:" "http://localhost:8080"
}

acao="${1:-}"
modo="$(modo_padrao)"
[ "${2:-}" = "--local" ] && modo=local
[ "${2:-}" = "--cluster" ] && modo=cluster

case "$acao" in
  subir)  subir "$modo" ;;
  parar)  parar ;;
  status) mostrar_status ;;
  *)
    echo "Uso: $0 {subir|parar|status} [--local|--cluster]"
    echo "  subir    sobe Kafka/Postgres, a app (k3d ou local) e o console Streamlit"
    echo "  parar    derruba console, app, port-forward e containers (volumes ficam)"
    echo "  status   mostra o que esta no ar e os links"
    exit 1
    ;;
esac
