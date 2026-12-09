#!/usr/bin/env bash
# Testa o receptor de webhooks com vários cenários.
#
# Uso:
#   ./scripts/testar-webhooks.sh
#   URL=http://localhost:8080/webhooks SEGREDO=troque-isto ./scripts/testar-webhooks.sh

URL="${URL:-http://localhost:8080/webhooks}"
SEGREDO="${SEGREDO:-troque-isto}" # precisa ser igual ao SEGREDO do WebhookController

VERDE=$'\e[32m'
VERMELHO=$'\e[31m'
AMARELO=$'\e[33m'
RESET=$'\e[0m'
PASSOU=0
FALHOU=0

# assinar <body>  ->  imprime o HMAC-SHA256 do body em hexadecimal
assinar() {
  printf '%s' "$1" | openssl dgst -sha256 -hmac "$SEGREDO" | awk '{print $NF}'
}

# agora  ->  data/hora UTC, para o body nunca ser igual ao anterior
agora() {
  date -u +%Y-%m-%dT%H:%M:%S.%3NZ
}

titulo() {
  printf '\n%s== %s ==%s\n' "$AMARELO" "$1" "$RESET"
}

# enviar <status esperado> <assinatura|-> <empresa> <erp> <evento> <body>
# Se a assinatura for "-", o header X-Signature NÃO é enviado.
enviar() {
  local esperado="$1" assinatura="$2" empresa="$3" erp="$4" evento="$5" body="$6"

  local headers=(
    -H 'Content-Type: application/json'
    -H "X-Empresa: $empresa"
    -H "X-Erp: $erp"
    -H "X-Evento: $evento"
  )
  if [[ "$assinatura" != "-" ]]; then
    headers+=(-H "X-Signature: $assinatura")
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
titulo "1. Evento válido (espera 202)"
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 202 "$(assinar "$BODY")" empresaX erp-exemplo VENDAS "$BODY"

# ---------------------------------------------------------------------------
titulo "2. Assinatura inválida (espera 401)"
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 401 "assinatura-falsa-123" empresaX erp-exemplo VENDAS "$BODY"

# ---------------------------------------------------------------------------
titulo "3. Sem o header de assinatura (espera 400)"
BODY="{\"produto\":\"X\",\"data\":\"$(agora)\"}"
enviar 400 "-" empresaX erp-exemplo VENDAS "$BODY"

# ---------------------------------------------------------------------------
titulo "4. Body alterado depois de assinado (espera 401)"
BODY_ORIGINAL="{\"produto\":\"X\",\"valor\":10,\"data\":\"$(agora)\"}"
ASSINATURA="$(assinar "$BODY_ORIGINAL")"
BODY_ADULTERADO="${BODY_ORIGINAL/\"valor\":10/\"valor\":9999}"
enviar 401 "$ASSINATURA" empresaX erp-exemplo VENDAS "$BODY_ADULTERADO"

# ---------------------------------------------------------------------------
titulo "5. Mesmo evento enviado duas vezes (hoje aceita as duas: 202 e 202)"
echo "   (quando tivermos idempotência, o segundo vira 'duplicado', como seu status 5)"
BODY="{\"pedido\":1001,\"data\":\"$(agora)\"}"
ASSINATURA="$(assinar "$BODY")"
enviar 202 "$ASSINATURA" empresaX erp-exemplo NOTA_FISCAL "$BODY"
enviar 202 "$ASSINATURA" empresaX erp-exemplo NOTA_FISCAL "$BODY"

# ---------------------------------------------------------------------------
titulo "6. Rajada: 9 eventos em 3 chaves diferentes (espera 202 em todos)"
echo "   Olhe o console da aplicação: a mesma chave deve cair sempre na mesma partição,"
echo "   com offsets crescentes."
for i in 1 2 3; do
  for chave in "empresaX erp-exemplo VENDAS" "empresaY erp-exemplo ESTOQUE" "empresaZ erp-exemplo PRODUTOS"; do
    read -r empresa erp evento <<<"$chave"
    BODY="{\"seq\":$i,\"empresa\":\"$empresa\",\"data\":\"$(agora)\"}"
    enviar 202 "$(assinar "$BODY")" "$empresa" "$erp" "$evento" "$BODY"
  done
done

# ---------------------------------------------------------------------------
titulo "Resumo"
printf '%s%d passaram%s, %s%d falharam%s\n' "$VERDE" "$PASSOU" "$RESET" "$VERMELHO" "$FALHOU" "$RESET"
[[ "$FALHOU" -eq 0 ]]
