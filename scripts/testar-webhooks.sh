#!/usr/bin/env bash
# Testa o receptor de webhooks com vários cenários.
#
# Uso:
#   ./scripts/testar-webhooks.sh
#   URL=http://localhost:8080/webhooks SEGREDO=troque-isto ./scripts/testar-webhooks.sh

URL="${URL:-http://localhost:8080/webhooks}"
SEGREDO="${SEGREDO:-troque-isto}" # precisa ser igual ao segredo configurado (integracao ou global)

VERDE=$'\e[32m'
VERMELHO=$'\e[31m'
AMARELO=$'\e[33m'
RESET=$'\e[0m'
PASSOU=0
FALHOU=0

# assinar <empresa> <erp> <evento> <timestamp> <body>  ->  HMAC-SHA256 em hexadecimal
# Mesma fórmula do AssinaturaHmac v2: campos separados por \n, body por último.
assinar() {
  printf '%s\n%s\n%s\n%s\n%s' "$1" "$2" "$3" "$4" "$5" \
    | openssl dgst -sha256 -hmac "$SEGREDO" | awk '{print $NF}'
}

# agora  ->  data/hora UTC, para o body nunca ser igual ao anterior
agora() {
  date -u +%Y-%m-%dT%H:%M:%S.%3NZ
}

titulo() {
  printf '\n%s== %s ==%s\n' "$AMARELO" "$1" "$RESET"
}

# enviar <status esperado> <assinatura|-> <empresa> <erp> <evento> <body> [timestamp]
# Se a assinatura for "-", os headers X-Signature/X-Signature-Version/X-Timestamp NÃO são enviados.
enviar() {
  local esperado="$1" assinatura="$2" empresa="$3" erp="$4" evento="$5" body="$6"
  local timestamp="${7:-}"

  local headers=(
    -H 'Content-Type: application/json'
    -H "X-Empresa: $empresa"
    -H "X-Erp: $erp"
    -H "X-Evento: $evento"
  )
  if [[ "$assinatura" != "-" ]]; then
    headers+=(-H "X-Signature: $assinatura")
    headers+=(-H 'X-Signature-Version: v2')
    headers+=(-H "X-Timestamp: $timestamp")
  fi

  local status
  status=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$URL" "${headers[@]}" -d "$body")

  if [[ "$status" == "000" ]]; then
    printf '%sA aplicação não respondeu em %s. Ela está rodando?%s\n' "$VERMELHO" "$URL" "$RESET"
    exit 1
  fi

  if [[ "$status" == "$esperado" ]]; then
    printf '%s[OK]%s    %s/%s/%s -> %s\n' "$VERDE" "$RESET" "$empresa" "$erp" "$evento" "$status"
    PASSOU=$((PASSOU + 1))
  else
    printf '%s[FALHA]%s %s/%s/%s -> recebido %s, esperado %s\n' \
      "$VERMELHO" "$RESET" "$empresa" "$erp" "$evento" "$status" "$esperado"
    FALHOU=$((FALHOU + 1))
  fi
}

# ---------------------------------------------------------------------------
titulo "1. Evento válido v2 (espera 202)"
TS=$(date +%s)
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 202 "$(assinar empresaX erp-exemplo VENDAS "$TS" "$BODY")" empresaX erp-exemplo VENDAS "$BODY" "$TS"

# ---------------------------------------------------------------------------
titulo "2. Assinatura inválida (espera 401)"
TS=$(date +%s)
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 401 "assinatura-falsa-123" empresaX erp-exemplo VENDAS "$BODY" "$TS"

# ---------------------------------------------------------------------------
titulo "3. Sem o header de assinatura (espera 400)"
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 400 "-" empresaX erp-exemplo VENDAS "$BODY"

# ---------------------------------------------------------------------------
titulo "4. Body alterado depois de assinado (espera 401)"
TS=$(date +%s)
BODY_ORIGINAL="{\"produto\":\"X\",\"valor\":10,\"data\":\"$(agora)\"}"
ASSINATURA="$(assinar empresaX erp-exemplo VENDAS "$TS" "$BODY_ORIGINAL")"
BODY_ADULTERADO="${BODY_ORIGINAL/\"valor\":10/\"valor\":9999}"
enviar 401 "$ASSINATURA" empresaX erp-exemplo VENDAS "$BODY_ADULTERADO" "$TS"

# ---------------------------------------------------------------------------
titulo "5. X-Evento trocado depois de assinado (espera 401)"
TS=$(date +%s)
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
ASSINATURA="$(assinar empresaX erp-exemplo VENDAS "$TS" "$BODY")"
enviar 401 "$ASSINATURA" empresaX erp-exemplo ESTOQUE "$BODY" "$TS"

# ---------------------------------------------------------------------------
titulo "6. Mesmo evento enviado duas vezes (hoje aceita as duas: 202 e 202)"
echo "   (o consumidor marca a segunda como duplicado: status 5)"
TS=$(date +%s)
BODY="{\"pedido\":1001,\"data\":\"$(agora)\"}"
ASSINATURA="$(assinar empresaX erp-exemplo NOTA_FISCAL "$TS" "$BODY")"
enviar 202 "$ASSINATURA" empresaX erp-exemplo NOTA_FISCAL "$BODY" "$TS"
enviar 202 "$ASSINATURA" empresaX erp-exemplo NOTA_FISCAL "$BODY" "$TS"

# ---------------------------------------------------------------------------
titulo "7. Rajada: 9 eventos em 3 chaves diferentes (espera 202 em todos)"
echo "   Olhe o console da aplicação: a mesma chave deve cair sempre na mesma partição,"
echo "   com offsets crescentes."
for i in 1 2 3; do
  for chave in "empresaX erp-exemplo VENDAS" "empresaY erp-exemplo ESTOQUE" "empresaZ erp-exemplo PRODUTOS"; do
    read -r empresa erp evento <<<"$chave"
    TS=$(date +%s)
    BODY="{\"seq\":$i,\"empresa\":\"$empresa\",\"data\":\"$(agora)\"}"
    enviar 202 "$(assinar "$empresa" "$erp" "$evento" "$TS" "$BODY")" "$empresa" "$erp" "$evento" "$BODY" "$TS"
  done
done

# ---------------------------------------------------------------------------
titulo "8. Timestamp fora da janela anti-replay (espera 401)"
TS=$(( $(date +%s) - 1000 )) # janela padrão = 300 s
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 401 "$(assinar empresaX erp-exemplo VENDAS "$TS" "$BODY")" empresaX erp-exemplo VENDAS "$BODY" "$TS"

# ---------------------------------------------------------------------------
titulo "Resumo"
printf '%s%d passaram%s, %s%d falharam%s\n' "$VERDE" "$PASSOU" "$RESET" "$VERMELHO" "$FALHOU" "$RESET"
[[ "$FALHOU" -eq 0 ]]
