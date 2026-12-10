// Pipeline declarativo do receptor de webhooks.
//
// Cada stage e um passo que ja rodamos na mao: testar, empacotar, construir a
// imagem, importar no k3d e trocar a imagem do Deployment. O CI so automatiza
// a ordem e falha cedo: se o teste quebra, nada e publicado.
pipeline {
    agent any

    options {
        timestamps()
        // Duas execucoes do mesmo job nao podem mexer no mesmo cluster ao
        // mesmo tempo (uma faria rollout em cima da outra).
        disableConcurrentBuilds()
        // Guarda so as 10 ultimas execucoes: workspace e historico crescem.
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    parameters {
        // Build sempre roda; publicar no cluster e sob demanda. Em um
        // Multibranch Pipeline daria para trocar por when { branch 'main' },
        // mas no job simples o GIT_BRANCH nem sempre esta preenchido.
        booleanParam(name: 'DEPLOY', defaultValue: true,
                     description: 'Publicar no k3d e rodar o smoke test?')
        // Scans de seguranca (gitleaks/Semgrep/Trivy) falham o build quando true.
        // Comece false: a primeira execucao serve de relatorio para calibrar.
        booleanParam(name: 'SEGURANCA_BLOQUEIA', defaultValue: false,
                     description: 'Falhar o build quando os scans acharem problema?')
    }

    environment {
        IMAGEM    = 'webhook-receiver'
        // Tag = commit curto: da para correlacionar o pod rodando com o
        // commit exato no git (kubectl describe mostra a imagem).
        TAG       = "${env.GIT_COMMIT ? env.GIT_COMMIT.take(7) : 'dev'}"
        CLUSTER   = 'webhooks'
        NAMESPACE = 'default'
    }

    stages {
        stage('Front') {
            steps {
                // O agente Jenkins nao tem Node: o front roda no node:24-alpine.
                // --volumes-from reusa os mounts do container Jenkins: o workspace
                // e um bind do host, entao "-v $PWD" apontaria para um caminho que
                // o daemon docker (no host) nao conhece. --user evita node_modules
                // e dist com dono root no workspace.
                sh '''
                    docker run --rm --volumes-from jenkins \
                        --user "$(id -u):$(id -g)" -e HOME=/tmp \
                        -w "$WORKSPACE/plataforma-web" \
                        node:24-alpine sh -c "npm ci && npm test && npm run build"
                '''
            }
        }

        stage('Testes') {
            steps {
                sh './mvnw -B test'
            }
            post {
                always {
                    // Publica o relatorio no Jenkins mesmo quando o stage falha.
                    junit 'target/surefire-reports/*.xml'
                }
            }
        }

        stage('Segredos') {
            steps {
                // gitleaks procura credencial commitada; no CI o workspace e um
                // checkout limpo (sem .venv/target). A allowlist do repo silencia
                // os falsos positivos conhecidos (.gitleaks.toml).
                // Sem SEGURANCA_BLOQUEIA, achado (exit 1) vira relatorio; erro da
                // ferramenta (exit 2+) sempre falha o build.
                sh '''
                    rc=0
                    docker run --rm --volumes-from jenkins -w "$WORKSPACE" \
                        zricethezav/gitleaks:latest detect --no-git --source . \
                        --config .gitleaks.toml --redact --verbose || rc=$?
                    if [ "$rc" -eq 1 ] && [ "${SEGURANCA_BLOQUEIA:-false}" != "true" ]; then rc=0; fi
                    exit "$rc"
                '''
            }
        }

        stage('SAST') {
            steps {
                // Semgrep: regras de seguranca para o Java do backend e o TS do
                // front (ele respeita o .gitignore). SEMGREP_SRC_DIRECTORY e
                // necessario porque a imagem exige o codigo em /src quando roda
                // em Docker, e o workspace do Jenkins fica em outro caminho.
                sh '''
                    rc=0
                    docker run --rm --volumes-from jenkins -w "$WORKSPACE" \
                        -e SEMGREP_SRC_DIRECTORY="$WORKSPACE" \
                        semgrep/semgrep:latest semgrep scan \
                        --config p/java --config p/typescript --metrics=off --error || rc=$?
                    if [ "$rc" -eq 1 ] && [ "${SEGURANCA_BLOQUEIA:-false}" != "true" ]; then rc=0; fi
                    exit "$rc"
                '''
            }
        }

        stage('Pacote') {
            steps {
                // -Pweb embute o dist/ buildado no stage Front.
                sh './mvnw -B -Pweb -DskipTests package'
            }
        }

        stage('Imagem Docker') {
            steps {
                // Dockerfile multi-stage: o jar e gerado fora, a imagem so
                // empacota. Mesma tag do commit e "latest" para conveniencia.
                sh "docker build -t ${IMAGEM}:${TAG} -t ${IMAGEM}:latest ."
            }
        }

        stage('Imagem segura') {
            steps {
                // Depois do build: vulnerabilidades do SO base e das dependencias
                // do jar. --exit-code 2 separa achado (2) de erro da ferramenta (1):
                // em modo relatorio so o achado e tolerado. O cache fica num volume
                // (o banco tem ~1 GB; sem ele cada build baixa tudo de novo e o
                // primeiro build estourou o timeout de 5 min no meio do scan).
                sh '''
                    rc=0
                    docker run --rm --volumes-from jenkins -v trivy_cache:/root/.cache/trivy \
                        aquasec/trivy:latest image --scanners vuln \
                        --severity HIGH,CRITICAL --exit-code 2 --timeout 10m \
                        ${IMAGEM}:${TAG} || rc=$?
                    if [ "$rc" -eq 2 ] && [ "${SEGURANCA_BLOQUEIA:-false}" != "true" ]; then rc=0; fi
                    exit "$rc"
                '''
            }
        }

        stage('Deploy no k3d') {
            // PR/feature roda ate a imagem; a branch principal publica.
            when {
                allOf {
                    expression { params.DEPLOY }
                    not { changeRequest() }
                }
            }
            steps {
                // O no do k3d nao puxa do docker local: importa a imagem.
                sh "k3d image import ${IMAGEM}:${TAG} -c ${CLUSTER}"
                // k3d pode logar erro de ingest e mesmo assim sair com 0 (imagem
                // truncada -> ImagePullBackOff). Confere no containerd do no
                // (container do no = k3d-<cluster>-server-0).
                sh "docker exec k3d-${CLUSTER}-server-0 ctr -n k8s.io images ls -q | grep -F '${IMAGEM}:${TAG}'"
                // Troca a imagem do pod: o Deployment faz rolling update
                // respeitando maxUnavailable: 0 + readinessProbe.
                sh "kubectl -n ${NAMESPACE} set image deployment/webhook-receiver app=${IMAGEM}:${TAG}"
                // Falha o build se o rollout nao terminar (pod em CrashLoop, etc.).
                sh "kubectl -n ${NAMESPACE} rollout status deployment/webhook-receiver --timeout=180s"
            }
        }

        stage('Smoke test') {
            when {
                allOf {
                    expression { params.DEPLOY }
                    not { changeRequest() }
                }
            }
            steps {
                // O Service e ClusterIP: de dentro do cluster nao ha IP
                // publico. Port-forward da um caminho e o script confere
                // assinatura valida, invalida, header ausente e rajada.
                sh '''
                    kubectl -n $NAMESPACE port-forward svc/webhook-receiver 8080:80 >/tmp/port-forward.log 2>&1 &
                    PF=$!
                    trap 'kill $PF 2>/dev/null' EXIT
                    for i in $(seq 1 30); do
                        curl -sf localhost:8080/actuator/health/readiness && break
                        sleep 1
                    done
                    ./scripts/testar-webhooks.sh
                '''
            }
        }
    }

    post {
        success {
            echo "Deploy do commit ${TAG} concluido."
        }
        failure {
            echo "Pipeline falhou no commit ${TAG}."
        }
    }
}
