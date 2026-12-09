#!/usr/bin/env bash
# Sobe/desce o Jenkins local e dispara builds do job "webhook-receiver".
#
# Uso:
#   ./scripts/jenkins.sh start      # cria/sobe o container, safe.directory e espera a 8090
#   ./scripts/jenkins.sh stop       # para o container (volume jenkins_home fica)
#   ./scripts/jenkins.sh status     # container, HTTP 8090 e ultimo build
#   ./scripts/jenkins.sh build      # dispara com DEPLOY=false (testa/empacota, nao publica)
#   ./scripts/jenkins.sh deploy     # preflight + DEPLOY=true e acompanha o console
#   ./scripts/jenkins.sh logs [N]   # console do ultimo build (default 80 linhas)
#
# O container e o job sao os mesmos documentados em docs/COMANDOS.md.
set -uo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"
RUN="$RAIZ/.run"
mkdir -p "$RUN"

CONTAINER=jenkins
URL=http://localhost:8090
JOB=webhook-receiver
COOKIE="$RUN/jenkins.cookies"

if [ -t 1 ]; then
  VERDE=$'\033[32m'; VERMELHO=$'\033[31m'; AMARELO=$'\033[33m'
  AZUL=$'\033[34m'; NEGRITO=$'\033[1m'; FIM=$'\033[0m'
else
  VERDE=""; VERMELHO=""; AMARELO=""; AZUL=""; NEGRITO=""; FIM=""
fi

passo() {
  echo
  if [ $# -ge 2 ]; then
    echo "${AZUL}${NEGRITO}[$1]${FIM} $2"
  else
    echo "${AZUL}${NEGRITO}$1${FIM}"
  fi
}
ok()    { echo "  ${VERDE}OK${FIM}     $*"; }
aviso() { echo "  ${AMARELO}AVISO${FIM}  $*"; }
falha() { echo "  ${VERMELHO}FALHOU${FIM} $*"; }

porta_aberta() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

esperar_http() { # url segundos
  local url=$1 segundos=$2
  for _ in $(seq 1 "$segundos"); do
    curl -sf --max-time 2 "$url" >/dev/null 2>&1 && return 0
    sleep 1
  done
  return 1
}

container_estado() { # running | exited | ausente
  if ! docker inspect "$CONTAINER" >/dev/null 2>&1; then
    echo ausente
    return
  fi
  docker inspect -f '{{.State.Status}}' "$CONTAINER"
}

ler_campo_json() { # campo (do stdin)
  python3 -c 'import json,sys; valor=json.load(sys.stdin).get(sys.argv[1]); print("" if valor is None else valor)' "$1" 2>/dev/null
}

numero_ultimo_build() {
  curl -s --max-time 3 "$URL/job/$JOB/lastBuild/api/json" 2>/dev/null | ler_campo_json number
}

garantir_jenkins() {
  docker info >/dev/null 2>&1 || { falha "docker daemon nao responde"; return 1; }

  local estado
  estado="$(container_estado)"
  passo 1/3 "Container $CONTAINER ($estado)"
  if [ "$estado" = ausente ]; then
    if porta_aberta 8090; then
      falha "8090 ocupada por outro processo: pare-o antes de criar o Jenkins"
      return 1
    fi
    if ! docker volume inspect jenkins_home >/dev/null 2>&1; then
      aviso "volume jenkins_home nao existe: o Jenkins sobe sem plugins/config"
      aviso "instale os plugins como em docs/COMANDOS.md (secao Jenkins local)"
    fi
    docker run -d --name "$CONTAINER" --network host --user root \
      -e JENKINS_OPTS="--httpPort=8090" \
      -e JAVA_OPTS="-Xmx512m -Djenkins.install.runSetupWizard=false -Dhudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT=true" \
      -e MAVEN_OPTS="-Xmx512m" \
      -e CASC_JENKINS_CONFIG=/var/jenkins_home/casc/jenkins.yaml \
      -v jenkins_home:/var/jenkins_home \
      -v /var/run/docker.sock:/var/run/docker.sock \
      -v "$RAIZ:/workspace" \
      -v "$HOME/.kube:/root/.kube" \
      -v "$HOME/.m2:/root/.m2" \
      -v /usr/bin/docker:/usr/local/bin/docker \
      -v "$HOME/.local/bin/kubectl:/usr/local/bin/kubectl" \
      -v "$HOME/.local/bin/k3d:/usr/local/bin/k3d" \
      -v "$RAIZ/ci:/var/jenkins_home/casc" \
      jenkins/jenkins:lts-jdk21 >/dev/null || { falha "docker run"; return 1; }
    ok "container criado"
  elif [ "$estado" != running ]; then
    docker start "$CONTAINER" >/dev/null || { falha "docker start"; return 1; }
    ok "container iniciado"
  else
    aviso "container $CONTAINER ja esta rodando"
  fi

  passo 2/3 "Permissao do repositorio para o git do Jenkins"
  local dir
  for dir in /workspace /workspace/.git; do
    # O git dentro do container roda como root e o repo pertence ao bruno:
    # sem safe.directory ele recusa ("dubious ownership") e o checkout falha.
    if docker exec "$CONTAINER" git config --global --get-all safe.directory 2>/dev/null | grep -qxF "$dir"; then
      ok "safe.directory $dir"
    elif docker exec "$CONTAINER" git config --global --add safe.directory "$dir"; then
      ok "safe.directory $dir adicionado"
    else
      falha "nao consegui configurar safe.directory $dir"
      return 1
    fi
  done

  passo 3/3 "Esperando o Jenkins responder"
  if esperar_http "$URL/login" 90; then
    ok "Jenkins pronto em $URL"
  else
    falha "Jenkins nao respondeu em 90s (veja: docker logs $CONTAINER)"
    return 1
  fi
}

parar() {
  local estado
  estado="$(container_estado)"
  case "$estado" in
    ausente) aviso "container $CONTAINER nao existe" ;;
    running)
      docker stop "$CONTAINER" >/dev/null && ok "Jenkins parado (container e volume jenkins_home preservados)"
      ;;
    *) aviso "container $CONTAINER ja esta parado ($estado)" ;;
  esac
}

mostrar_status() {
  local estado codigo numero resultado duracao imagem replicas
  estado="$(container_estado)"
  echo "${NEGRITO}Jenkins${FIM}: container ${NEGRITO}$estado${FIM} (${CONTAINER})"
  codigo="$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "$URL/login")"
  echo "  HTTP $codigo em $URL"

  if [ "$codigo" != 000 ]; then
    local info
    info="$(curl -s --max-time 3 "$URL/job/$JOB/lastBuild/api/json")"
    numero="$(ler_campo_json number <<< "$info")"
    if [ -n "$numero" ]; then
      resultado="$(ler_campo_json result <<< "$info")"
      duracao="$(ler_campo_json duration <<< "$info")"
      echo "  ultimo build: #$numero ${resultado:-em andamento} ($(( ${duracao:-0} / 1000 ))s)"
    else
      echo "  ultimo build: nenhum"
    fi
  fi

  imagem="$(kubectl --context k3d-webhooks get deployment webhook-receiver -o jsonpath='{.spec.template.spec.containers[0].image}' 2>/dev/null)"
  replicas="$(kubectl --context k3d-webhooks get deployment webhook-receiver -o jsonpath='{.status.readyReplicas}/{.spec.replicas}' 2>/dev/null)"
  echo "  k3d: ${imagem:-cluster fora do ar} (${replicas:-?} prontas)"
  porta_aberta 8080 && echo "  8080: ocupada" || echo "  8080: livre (ok para o smoke test)"
}

preflight() { # deploy(true|false)
  local deploy=$1 problemas=0 replicas contextos
  passo "Checagens antes de disparar"

  if [ -n "$(git status --porcelain)" ]; then
    falha "git sujo: o Jenkins builda o HEAD, nao a pasta de trabalho (commite antes)"
    problemas=1
  else
    ok "git limpo (builda $(git rev-parse --short HEAD))"
  fi

  if porta_aberta 5433; then
    ok "Postgres na 5433"
  else
    falha "Postgres fora do ar (docker compose up -d)"
    problemas=1
  fi

  if porta_aberta 9092; then
    ok "Kafka na 9092"
  else
    falha "Kafka fora do ar (docker compose up -d)"
    problemas=1
  fi

  if [ "$deploy" = true ]; then
    if porta_aberta 8080; then
      falha "8080 ocupada: o smoke test precisa dela livre (kill \$(cat .run/port-forward.pid))"
      problemas=1
    else
      ok "8080 livre para o smoke test"
    fi

    contextos="$(kubectl config get-contexts -o name 2>/dev/null)"
    if grep -qx 'k3d-webhooks' <<< "$contextos"; then
      ok "contexto k3d-webhooks"
    else
      falha "contexto k3d-webhooks ausente (cluster k3d fora do ar?)"
      problemas=1
    fi

    replicas="$(kubectl --context k3d-webhooks get deployment webhook-receiver -o jsonpath='{.spec.replicas}' 2>/dev/null)"
    if [ "${replicas:-0}" -ge 1 ] 2>/dev/null; then
      ok "deployment com $replicas replica(s)"
    else
      falha "deployment em ${replicas:-?} replicas: kubectl scale deployment/webhook-receiver --replicas=1"
      problemas=1
    fi
  fi

  [ "$problemas" = 0 ]
}

disparar() { # deploy(true|false)
  local deploy=$1 antes numero crumb_json campo crumb codigo
  garantir_jenkins || return 1
  preflight "$deploy" || { falha "corrija as checagens acima e rode de novo"; return 1; }

  antes="$(numero_ultimo_build)"
  passo "Disparando build (DEPLOY=$deploy)"
  # O crumb e amarrado ao cookie da mesma sessao: pegue com -c e envie com -b.
  crumb_json="$(curl -s -c "$COOKIE" "$URL/crumbIssuer/api/json")"
  campo="$(sed -n 's/.*"crumbRequestField":"\([^"]*\)".*/\1/p' <<< "$crumb_json")"
  crumb="$(sed -n 's/.*"crumb":"\([^"]*\)".*/\1/p' <<< "$crumb_json")"
  if [ -z "$campo" ] || [ -z "$crumb" ]; then
    falha "nao consegui obter o crumb do Jenkins"
    return 1
  fi

  codigo="$(curl -s -o /dev/null -w '%{http_code}' -b "$COOKIE" \
    -H "$campo: $crumb" -X POST "$URL/job/$JOB/buildWithParameters?DEPLOY=$deploy")"
  case "$codigo" in
    201) ok "build enfileirado" ;;
    403) falha "Jenkins recusou o POST (403): autenticacao/crumb"; return 1 ;;
    *) falha "POST do build devolveu HTTP $codigo"; return 1 ;;
  esac

  numero=""
  for _ in $(seq 1 120); do
    local atual
    atual="$(numero_ultimo_build)"
    if [ -n "$atual" ] && [ -n "$antes" ] && [ "$atual" -gt "$antes" ]; then
      numero=$atual
      break
    fi
    if [ -z "$antes" ] && [ -n "$atual" ]; then
      numero=$atual
      break
    fi
    sleep 1
  done
  if [ -z "$numero" ]; then
    falha "o build nao iniciou em 120s (fila presa? veja $URL)"
    return 1
  fi
  ok "build #$numero iniciado"

  acompanhar "$numero"
}

acompanhar() { # numero
  local numero=$1 info construindo resultado inicio agora decorrido=0
  inicio="$(date +%s)"
  echo
  echo -n "  aguardando"
  while :; do
    info="$(curl -s --max-time 3 "$URL/job/$JOB/$numero/api/json")"
    construindo="$(ler_campo_json building <<< "$info")"
    [ "$construindo" = False ] && break
    agora="$(date +%s)"; decorrido=$((agora - inicio))
    echo -n "."
    sleep 5
  done
  echo " (${decorrido}s)"
  echo
  resultado="$(ler_campo_json result <<< "$info")"
  echo
  curl -s --max-time 10 "$URL/job/$JOB/$numero/consoleText" | tail -n 30
  echo
  if [ "$resultado" = SUCCESS ]; then
    ok "build #$numero: SUCCESS"
  else
    falha "build #$numero: ${resultado:-?} (console completo: $URL/job/$JOB/$numero/console)"
    return 1
  fi
}

mostrar_logs() { # linhas
  local linhas=${1:-80}
  curl -s --max-time 10 "$URL/job/$JOB/lastBuild/consoleText" | tail -n "$linhas"
}

acao="${1:-}"
case "$acao" in
  start)  garantir_jenkins ;;
  stop)   parar ;;
  status) mostrar_status ;;
  build)  disparar false ;;
  deploy) disparar true ;;
  logs)   mostrar_logs "${2:-80}" ;;
  *)
    echo "Uso: $0 {start|stop|status|build|deploy|logs [N]}"
    echo "  start   cria/sobe o container jenkins e espera http://localhost:8090"
    echo "  stop    para o container (o volume jenkins_home e os dados ficam)"
    echo "  status  container, HTTP, ultimo build e estado do k3d"
    echo "  build   dispara o job com DEPLOY=false (roda testes, nao publica)"
    echo "  deploy  checa o ambiente e dispara com DEPLOY=true, acompanhando o console"
    echo "  logs    console do ultimo build (N linhas, default 80)"
    exit 1
    ;;
esac
