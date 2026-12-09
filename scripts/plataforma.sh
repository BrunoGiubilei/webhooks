#!/usr/bin/env bash
# Sobe/desce o ambiente de estudo da plataforma de webhooks.
#
# Uso:
#   ./scripts/plataforma.sh start            # k3d (se existir) ou app local
#   ./scripts/plataforma.sh start --local    # forca Spring Boot local (perfil local)
#   ./scripts/plataforma.sh start --cluster  # forca app no k3d
#   ./scripts/plataforma.sh stop             # derruba app/infra e limpa recursos docker sem uso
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

tem_contexto_k3d() {
  local contextos
  contextos="$(kubectl config get-contexts -o name 2>/dev/null)"
  grep -qx "k3d-webhooks" <<< "$contextos"
}

rodando() { # arquivo de pid
  local arq=$1 pid padrao
  [ -f "$arq" ] || return 1
  pid="$(cat "$arq" 2>/dev/null)"
  [ -n "$pid" ] || return 1
  kill -0 "$pid" 2>/dev/null || return 1
  # Depois de reboot o PID pode ter sido reaproveitado por outro processo:
  # confira o comando, nao apenas o numero.
  case "$(basename "$arq")" in
    app.pid)          padrao='webhook-receiver' ;;
    port-forward.pid) padrao='port-forward' ;;
    *) return 0 ;;
  esac
  local saida
  saida="$(ps -p "$pid" -o args= 2>/dev/null)"
  grep -qF -- "$padrao" <<< "$saida"
}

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

modo_padrao() {
  # Contexto no kubeconfig sozinho nao basta: se os containers do k3d foram
  # removidos (ex.: limpeza total do Docker), o contexto fica orfao e o start
  # falharia. Sem o no, a unica coisa que da para subir e a app local.
  if tem_contexto_k3d && docker inspect k3d-webhooks-server-0 >/dev/null 2>&1; then
    echo cluster
  else
    echo local
  fi
}

modo_atual() {
  # O modo em que o ambiente esta de fato no ar; o padrao so vale se nada roda.
  if rodando "$RUN/app.pid"; then echo local
  elif rodando "$RUN/port-forward.pid"; then echo cluster
  else modo_padrao; fi
}

mostrar_links() {
  local modo=$1
  echo
  echo "${NEGRITO}Links${FIM}"
  link "Plataforma web (SPA) ." "http://localhost:8080"
  link "Saude da API ........." "http://localhost:8080/actuator/health"
  link "Metricas Prometheus .." "http://localhost:8080/actuator/prometheus"
  link "Receptor (POST) ......" "http://localhost:8080/webhooks"
  link "Postgres ............." "localhost:5433 (banco/usuario/senha: webhooks)"
  link "Kafka ................" "localhost:9092"
  echo
  echo "${NEGRITO}Login${FIM}: admin/admin123 (ADMIN) ou operador/operador123 (OPERADOR)"
  echo "${NEGRITO}Modo${FIM}: $modo   ${NEGRITO}Logs${FIM}: .run/"
}

esperar_docker() { # segundos
  docker info >/dev/null 2>&1 && return 0
  aviso "docker ainda nao respondeu; aguardando..."
  for _ in $(seq 1 "$1"); do
    sleep 1
    docker info >/dev/null 2>&1 && return 0
  done
  return 1
}

esperar_relogio() { # segundos
  command -v timedatectl >/dev/null 2>&1 || return 0
  for _ in $(seq 1 "$1"); do
    [ "$(timedatectl show -p NTPSynchronized --value 2>/dev/null)" = "yes" ] && return 0
    sleep 1
  done
  return 1
}

avisar_rtc_local() {
  command -v timedatectl >/dev/null 2>&1 || return 0
  if [ "$(timedatectl show -p LocalRTC --value 2>/dev/null)" = "yes" ]; then
    aviso "RTC em horario local: apos reboot o relogio fica ~3h adiantado ate o NTP e os certificados do k3d ficam invalidos"
    aviso "correcao permanente (uma vez, com sudo): timedatectl set-local-rtc 0"
  fi
}

garantir_no_rodando() {
  if ! docker inspect k3d-webhooks-server-0 >/dev/null 2>&1; then
    falha "no k3d-webhooks-server-0 nao existe (crie o cluster k3d primeiro)"
    return 1
  fi
  local nome
  for nome in k3d-webhooks-server-0 k3d-webhooks-serverlb; do
    docker inspect "$nome" >/dev/null 2>&1 || continue
    if [ "$(docker inspect -f '{{.State.Running}}' "$nome")" != "true" ]; then
      aviso "container $nome parado: iniciando..."
      docker start "$nome" >/dev/null || return 1
    fi
  done
}

estado_no() {
  kubectl get node k3d-webhooks-server-0 --request-timeout=5s \
    -o jsonpath='{.status.conditions[?(@.type=="Ready")].status}{" "}{.status.conditions[?(@.type=="Ready")].lastHeartbeatTime}' 2>/dev/null
}

lease_no() {
  # O Lease de kube-node-lease e renovado a cada ~10 s pelo kubelet: e o sinal
  # de vida ATUAL. O lastHeartbeatTime do Node so muda quando o kubelet reescreve
  # o status (~5 min), entao um no saudavel parece "velho" por ele.
  kubectl get lease -n kube-node-lease k3d-webhooks-server-0 --request-timeout=5s \
    -o jsonpath='{.spec.renewTime}' 2>/dev/null
}

esperar_no_pronto() { # segundos
  # Exige sinal de vida recente: status Ready velho (de antes do reboot) nao conta.
  local n=$1 estado pronto hb renovado t agora limite
  for _ in $(seq 1 "$n"); do
    estado="$(estado_no)"
    pronto="${estado%% *}"
    hb="${estado#* }"
    if [ "$pronto" = "True" ]; then
      renovado="$(lease_no)"
      agora="$(date +%s)"
      if [ -n "$renovado" ]; then
        t="$(date -d "$renovado" +%s 2>/dev/null || echo 0)"
        limite=60
      else
        t="$(date -d "$hb" +%s 2>/dev/null || echo 0)"
        limite=120
      fi
      if [ "$t" -gt 0 ] && [ $((agora - t)) -le "$limite" ] && [ $((t - agora)) -le "$limite" ]; then
        return 0
      fi
    fi
    sleep 2
  done
  return 1
}

certificados_no_futuro() {
  # Certificado gerado com o relogio adiantado tem notBefore no futuro.
  # Varre agent/ e server/ do k3s (nao so o kubelet: em 08/12 o
  # serving-kube-apiserver.crt derrubou o API server inteiro). Um unico exec
  # le os arquivos com marcador; o openssl roda no host. Imprime os afetados.
  local agora linha arq pem="" inicio inicio_s
  agora="$(date +%s)"
  docker exec k3d-webhooks-server-0 sh -c '
    find /var/lib/rancher/k3s/agent /var/lib/rancher/k3s/server -maxdepth 4 -name "*.crt" 2>/dev/null |
    while read -r f; do echo "ARQ:$f"; cat "$f" 2>/dev/null; done' 2>/dev/null |
  while IFS= read -r linha; do
    case "$linha" in
      ARQ:*) arq="${linha#ARQ:}"; pem="" ;;
      *"END CERTIFICATE"*)
        inicio="$(printf '%s\n%s\n' "$pem" "$linha" | openssl x509 -noout -startdate 2>/dev/null | cut -d= -f2)"
        pem=""
        [ -n "$inicio" ] || continue
        inicio_s="$(LC_ALL=C date -d "$inicio" +%s 2>/dev/null || echo 0)"
        [ "$inicio_s" -gt "$agora" ] && echo "$arq"
        ;;
      *) pem+="$linha"$'\n' ;;
    esac
  done | sort -u
}

garantir_no_k3d() {
  avisar_rtc_local
  # Relogio errado gera certificados errados: espere o NTP ANTES de subir o no
  # (se o container estiver parado, subir agora envenenaria os certificados).
  if ! esperar_relogio 60; then
    falha "relogio do PC ainda nao sincronizado (NTP); aguarde alguns segundos e rode de novo"
    return 1
  fi
  garantir_no_rodando || return 1
  if ! kubectl config use-context k3d-webhooks >/dev/null 2>&1; then
    falha "contexto k3d-webhooks nao existe no kubeconfig"
    return 1
  fi

  # No pronto (heartbeat fresco) nao precisa de reparo.
  esperar_no_pronto 5 && return 0

  local futuros
  futuros="$(certificados_no_futuro)"
  if [ -n "$futuros" ]; then
    if grep -qiE '(^|/)[^/]*ca[^/]*\.crt$' <<< "$futuros"; then
      falha "CA do cluster gerada com o relogio adiantado: recrie o cluster"
      echo "    k3d cluster delete webhooks && k3d cluster create webhooks   (depois reimporte as imagens)"
      return 1
    fi
    aviso "certificados gerados com o relogio adiantado no boot: regenerando o no..."
    echo "$futuros" | sed 's/^/    /'
    # shellcheck disable=SC2086  # caminhos sem espaco, um por linha
    docker exec k3d-webhooks-server-0 rm -f $futuros
    docker restart k3d-webhooks-server-0 >/dev/null
    if esperar_no_pronto 120; then
      ok "no do k3d voltou a ficar Ready"
      aviso "para nao repetir: sudo timedatectl set-local-rtc 0 (RTC em UTC)"
      return 0
    fi
    falha "no do k3d continua NotReady depois de regenerar os certificados"
    echo "    confira: docker logs --tail 50 k3d-webhooks-server-0"
    return 1
  fi

  falha "no do k3d NotReady. Receita (ver HANDOFF.md):"
  echo "    1) confira o relogio: date -u && timedatectl"
  echo "    2) docker logs --tail 50 k3d-webhooks-server-0"
  echo "    3) se falar 'certificate ... not yet valid', rode de novo apos o NTP sincronizar"
  return 1
}

imagem_no_no() { # imagem
  local lista
  lista="$(docker exec k3d-webhooks-server-0 ctr -n k8s.io images ls -q 2>/dev/null)"
  # Compara o fim da linha (namespace/registry podem variar), sem SIGPIPE.
  grep -qF -- "/$1" <<< "$lista" || grep -qxF -- "$1" <<< "$lista"
}

importar_imagem_no_no() { # imagem
  # O `k3d image import` pode falhar e ainda imprimir "Successfully imported"
  # (tar com blob quebrado); o caminho direto devolve o erro do ctr e o
  # resultado e conferido por imagem_no_no em garantir_imagem_no_no.
  #
  # Imagem multi-arch: o docker save grava o INDEX com todas as plataformas,
  # mas o host so tem os blobs da plataforma local; o ctr tenta importar o
  # index inteiro e morre com "content digest ...: not found". --platform
  # exporta so a plataforma que realmente existe aqui.
  local plataforma args=(save)
  plataforma="$(docker image inspect -f '{{.Os}}/{{.Architecture}}' "$1" 2>/dev/null)"
  [ -n "$plataforma" ] && args+=(--platform "$plataforma")
  args+=("$1")
  docker "${args[@]}" | docker exec -i k3d-webhooks-server-0 ctr -n k8s.io images import -
}

garantir_imagem_no_no() { # imagem
  local imagem=$1 log
  imagem_no_no "$imagem" && return 0
  if ! docker image inspect "$imagem" >/dev/null 2>&1; then
    aviso "imagem $imagem nao existe no host: baixando..."
    docker pull "$imagem" >/dev/null 2>&1 || {
      falha "nao consegui baixar $imagem (internet/DNS?)"
      return 1
    }
  fi
  aviso "imagem $imagem ausente no no: importando..."
  log="$RUN/import-${imagem//\//_}.log"
  if ! importar_imagem_no_no "$imagem" > "$log" 2>&1; then
    falha "import de $imagem no no (veja $log)"
    return 1
  fi
  if imagem_no_no "$imagem"; then
    ok "imagem $imagem importada"
  else
    falha "import de $imagem disse sucesso, mas a imagem nao esta no no"
    return 1
  fi
}

garantir_pause() {
  garantir_imagem_no_no rancher/mirrored-pause:3.6
}

garantir_imagens_sistema() {
  # Com o disco acima de 85% o kubelet faz coleta de imagens: depois de um
  # reboot o no pode ficar sem coredns/local-path/metrics e os pods nem criam
  # sandbox. Reimporta do host (baixando se preciso) o que os deployments usam.
  local imagem falhou=0
  while read -r imagem; do
    [ -n "$imagem" ] || continue
    garantir_imagem_no_no "$imagem" || falhou=1
  done < <(kubectl get deploy -n kube-system \
    -o jsonpath='{range .items[*]}{.spec.template.spec.containers[*].image}{"\n"}{end}' 2>/dev/null)
  # Pods presos em ImagePullBackOff/ContainerCreating voltam sozinhos, mas
  # recriar acelera. ImagePullBackOff nao e fased Pending (o pod fica Running):
  # depois de importar a imagem, apagar o pod faz o kubelet tentar de novo ja.
  kubectl delete pod -n kube-system --field-selector=status.phase=Pending \
    --ignore-not-found --wait=false >/dev/null 2>&1 || true
  kubectl get pods -n kube-system \
    -o jsonpath='{range .items[*]}{.metadata.name}{" "}{.status.containerStatuses[*].state.waiting.reason}{"\n"}{end}' 2>/dev/null |
    while read -r pod motivo; do
      case "$motivo" in
        *ImagePull*|*ErrImage*) kubectl delete pod -n kube-system "$pod" --ignore-not-found --wait=false >/dev/null 2>&1 || true ;;
      esac
    done
  if [ "$falhou" = 1 ]; then
    aviso "alguma imagem do kube-system falhou; o cluster pode ficar degradado"
  fi
  return 0
}

construir_imagem_app() { # imagem
  # "Do zero" de verdade: depois de uma limpeza do Docker a imagem da app nao
  # existe em lugar nenhum. O jar e a imagem sao refeitos aqui (o Dockerfile
  # espera target/*.jar).
  local imagem=$1 perfis=()
  if [ -d plataforma-web/dist ]; then
    perfis=(-Pweb)
  else
    aviso "plataforma-web/dist ausente: a imagem sobe sem a SPA (apenas a API)"
    aviso "para embutir a interface: cd plataforma-web && npm ci && npm run build"
  fi
  aviso "imagem $imagem ausente: construindo (mvn package + docker build)..."
  ./mvnw -q -DskipTests package "${perfis[@]}" || { falha "maven package"; return 1; }
  docker build -t "$imagem" . || { falha "docker build -t $imagem ."; return 1; }
  ok "imagem $imagem construida"
}

garantir_imagem_app() { # imagem
  local imagem=$1
  imagem_no_no "$imagem" && return 0
  if ! docker image inspect "$imagem" >/dev/null 2>&1; then
    construir_imagem_app "$imagem" || return 1
  fi
  garantir_imagem_no_no "$imagem" || return 1
  REIMPORTOU_IMAGEM=1
}

subir() {
  local modo=$1

  esperar_docker 30 || { echo "  ${VERMELHO}FALHOU${FIM} docker daemon nao responde"; return 1; }

  passo 1/4 "Infraestrutura: Kafka + Postgres"
  if docker compose up -d; then ok "containers no ar"; else falha "docker compose up"; return 1; fi
  if esperar_porta 5433 30 && esperar_porta 9092 60; then
    ok "Postgres (5433) e Kafka (9092) respondendo"
  else
    falha "infra nao respondeu"; docker compose ps; return 1
  fi

  passo 2/4 "Aplicacao Spring Boot (modo $modo)"
  local jar imagem tag atual perfis=()
  if [ "$modo" = cluster ]; then
    if rodando "$RUN/app.pid"; then parar_pid app; fi
    garantir_no_k3d || return 1
    # A tag e o commit do checkout: a imagem que o start garante e a do codigo
    # que esta aqui, nao uma tag antiga que sobrou no Deployment.
    tag="$(git rev-parse --short HEAD 2>/dev/null || echo local)"
    imagem="webhook-receiver:$tag"
    atual="$(kubectl get deployment webhook-receiver -o jsonpath='{.spec.template.spec.containers[0].image}' 2>/dev/null)"
    if [ -n "$atual" ] && [ "$atual" != "$imagem" ]; then
      aviso "deployment aponta $atual; o start vai usar $imagem (HEAD do checkout)"
    fi
    garantir_pause || return 1
    garantir_imagens_sistema
    REIMPORTOU_IMAGEM=0
    garantir_imagem_app "$imagem" || return 1
    if [ -n "$atual" ] && [ "$atual" != "$imagem" ]; then
      kubectl set image deployment/webhook-receiver app="$imagem" >/dev/null \
        && ok "deployment atualizado para $imagem" \
        || { falha "kubectl set image deployment/webhook-receiver app=$imagem"; return 1; }
    fi
    if [ "$REIMPORTOU_IMAGEM" = 1 ]; then
      kubectl delete pod -l app=webhook-receiver --ignore-not-found --wait=false >/dev/null 2>&1 || true
    fi
    kubectl scale deployment/webhook-receiver --replicas=1 >/dev/null

    local tentativa pronto=0 espera
    for tentativa in 1 2; do
      if kubectl rollout status deployment/webhook-receiver --timeout=180s; then
        pronto=1
        break
      fi
      aviso "rollout falhou (tentativa $tentativa); diagnosticando..."
      if [ "$tentativa" = 1 ] && ! esperar_no_pronto 1; then
        aviso "no do k3d caiu durante o rollout; tentando reparar..."
        garantir_no_k3d || return 1
        continue
      fi
      espera="$(kubectl get pods -l app=webhook-receiver -o jsonpath='{.items[0].status.containerStatuses[0].state.waiting.reason}' 2>/dev/null)"
      if grep -qE 'ErrImagePull|ImagePullBackOff' <<< "$espera"; then
        aviso "pod preso na imagem; garantindo $imagem no no..."
        garantir_imagem_app "$imagem" || return 1
        kubectl delete pod -l app=webhook-receiver --ignore-not-found >/dev/null 2>&1 || true
        kubectl rollout status deployment/webhook-receiver --timeout=180s && pronto=1
      else
        falha "pod nao ficou pronto (motivo: ${espera:-desconhecido})"
        kubectl get pods -l app=webhook-receiver
        kubectl describe pod -l app=webhook-receiver | tail -20
      fi
    done
    [ "$pronto" = 1 ] || return 1
    ok "pod pronto no k3d"

    if rodando "$RUN/port-forward.pid" && esperar_http http://localhost:8080/actuator/health/readiness 3; then
      aviso "port-forward ja rodando"
    else
      parar_pid port-forward >/dev/null 2>&1 || true
      iniciar_fundo port-forward kubectl port-forward svc/webhook-receiver 8080:80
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
      if [ -d plataforma-web/dist ]; then
        perfis=(-Pweb)
      else
        aviso "plataforma-web/dist ausente: jar sem a SPA (apenas a API)"
      fi
      if ! ./mvnw -q -DskipTests package "${perfis[@]}"; then falha "maven package"; return 1; fi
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

  passo 3/4 "Checagem rapida da API"
  local codigo
  codigo="$(curl -s -o /dev/null -w '%{http_code}' -u admin:admin123 http://localhost:8080/api/eventos/resumo)"
  if [ "$codigo" = 200 ]; then ok "GET /api/eventos/resumo com admin: 200"; else aviso "API respondeu $codigo (esperado 200)"; fi

  passo 4/4 "Pronto"
  mostrar_links "$modo"
}

parar() {
  passo 1/4 "Aplicacao / port-forward"
  parar_pid port-forward
  parar_pid app
  if tem_contexto_k3d; then
    kubectl scale deployment/webhook-receiver --replicas=0 >/dev/null 2>&1 \
      && ok "deployment do k3d escalado para 0" \
      || aviso "nao consegui escalar o deployment (cluster fora?)"
  else
    aviso "contexto k3d-webhooks nao existe"
  fi

  passo 2/4 "Infraestrutura (Kafka + Postgres)"
  if docker compose down --remove-orphans; then
    ok "containers removidos (os volumes vao na limpeza abaixo)"
  else
    falha "docker compose down"
  fi

  passo 3/4 "Limpando recursos Docker nao usados (libera disco)"
  aviso "apaga imagens, cache, containers parados e volumes ANONIMOS sem uso"
  aviso "volumes nomeados (webhooks_pgdata, jenkins_home, k3d-*) ficam; para apaga-los: docker volume prune -a"
  docker image prune -a -f || aviso "image prune falhou"
  docker builder prune -f || aviso "builder prune falhou"

  # container prune + volume prune destroem o cluster k3d se os containers
  # dele estiverem parados (o script nao sabe recriar o cluster).
  local k3d_parado=0 nome
  for nome in k3d-webhooks-server-0 k3d-webhooks-serverlb; do
    if docker inspect "$nome" >/dev/null 2>&1 \
       && [ "$(docker inspect -f '{{.State.Running}}' "$nome")" != "true" ]; then
      k3d_parado=1
    fi
  done
  if [ "$k3d_parado" = 1 ]; then
    aviso "cluster k3d parado: pulando container prune e volume prune para nao apaga-lo"
  else
    docker container prune -f || aviso "container prune falhou"
    docker volume prune -f || aviso "volume prune falhou"
  fi

  passo 4/4 "Tudo parado"
  echo "  Para subir de novo (baixa/reconstroi o que faltar): ./scripts/plataforma.sh start"
}

mostrar_status() {
  local codigo modo pronto desejada
  modo="$(modo_atual)"
  echo "${NEGRITO}Infraestrutura${FIM}"
  docker compose ps 2>/dev/null || echo "  docker indisponivel"
  echo
  codigo="$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://localhost:8080/actuator/health/readiness)"
  echo "${NEGRITO}Aplicacao (8080)${FIM}: $([ "$codigo" = 000 ] && echo 'fora do ar' || echo "HTTP $codigo")"
  echo
  echo "${NEGRITO}Processos gerenciados pelo script${FIM} (modo: $modo)"
  for nome in port-forward app; do
    if rodando "$RUN/$nome.pid"; then
      echo "  $nome: rodando (PID $(cat "$RUN/$nome.pid"))"
    elif [ "$nome" = app ] && [ "$modo" = cluster ]; then
      pronto="$(kubectl get deployment webhook-receiver --request-timeout=3s -o jsonpath='{.status.readyReplicas}' 2>/dev/null)"
      desejada="$(kubectl get deployment webhook-receiver --request-timeout=3s -o jsonpath='{.spec.replicas}' 2>/dev/null)"
      if [ -z "$desejada" ]; then
        echo "  app: no k3d (cluster sem resposta)"
      elif [ "$desejada" = 0 ]; then
        echo "  app: parado (deployment do k3d em 0)"
      else
        echo "  app: no k3d (${pronto:-0}/$desejada prontos)"
      fi
    else
      echo "  $nome: parado"
    fi
  done
  echo
  link "Plataforma web:" "http://localhost:8080"
  link "API:" "http://localhost:8080/api"
}

acao="${1:-}"
modo="$(modo_padrao)"
[ "${2:-}" = "--local" ] && modo=local
[ "${2:-}" = "--cluster" ] && modo=cluster

case "$acao" in
  start)  subir "$modo" ;;
  stop)   parar ;;
  status) mostrar_status ;;
  *)
    echo "Uso: $0 {start|stop|status} [--local|--cluster]"
    echo "  start    sobe Kafka/Postgres e a app (k3d ou local, com a SPA embutida)"
    echo "  stop     derruba app, port-forward e containers e limpa imagens/cache/volumes sem uso"
    echo "  status   mostra o que esta no ar e os links"
    exit 1
    ;;
esac
