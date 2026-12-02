#!/usr/bin/env python3
"""Simula chamadas de webhook assinadas, como se fosse o ERP em producao.

Gera tres tipos de trafego, para exercitar os tres resultados da metrica:

  novo        -> 202, status 3 (sucesso)
  duplicado   -> 202, status 5 (mesmo body reenviado: duplicado de negocio)
  falha       -> 202, status 4 depois dos retries + mensagem na DLT

Uso:
    ./scripts/simular-carga.py --taxa 10 --segundos 60
    ./scripts/simular-carga.py --taxa 30 --segundos 120 --empresas 5
    ./scripts/simular-carga.py --sem-falhas          # consumidor acompanha a carga

So usa a biblioteca padrao (sem requests): pode rodar antes de criar o venv.
"""

import argparse
import hashlib
import hmac
import json
import random
import sys
import time
import urllib.error
import urllib.request
import uuid

TIPOS = ("novo", "duplicado", "falha")


def assinar(segredo: str, body: bytes) -> str:
    return hmac.new(segredo.encode("utf-8"), body, hashlib.sha256).hexdigest()


def enviar(url: str, segredo: str, empresa: str, erp: str, evento: str, body: bytes) -> int:
    requisicao = urllib.request.Request(
        url,
        data=body,
        method="POST",
        headers={
            "Content-Type": "application/json",
            "X-Signature": assinar(segredo, body),
            "X-Empresa": empresa,
            "X-Erp": erp,
            "X-Evento": evento,
        },
    )
    try:
        with urllib.request.urlopen(requisicao, timeout=10) as resposta:
            return resposta.status
    except urllib.error.HTTPError as erro:
        return erro.code
    except urllib.error.URLError as erro:
        return -1  # aplicacao fora do ar
    except Exception:
        return -2


def main() -> int:
    parser = argparse.ArgumentParser(description="Simula carga de webhooks assinados")
    parser.add_argument("--url", default="http://localhost:8080/webhooks")
    parser.add_argument("--segredo", default="troque-isto")
    parser.add_argument("--taxa", type=float, default=10.0, help="requisicoes por segundo")
    parser.add_argument("--segundos", type=int, default=60, help="0 = roda ate Ctrl+C")
    parser.add_argument("--empresas", type=int, default=3, help="quantidade de empresas")
    parser.add_argument("--evento", default="VENDAS")
    parser.add_argument("--erp", default="PROTHEUS")
    parser.add_argument("--pct-duplicado", type=int, default=13)
    parser.add_argument("--pct-falha", type=int, default=2)
    parser.add_argument("--sem-falhas", action="store_true", help="nao envia eventos que falham")
    parser.add_argument("--semente", type=int, default=None, help="semente do random")
    args = parser.parse_args()

    if args.semente is not None:
        random.seed(args.semente)

    empresas = [f"empresa{chr(ord('A') + i)}" for i in range(max(1, args.empresas))]
    pool_duplicados = []  # (empresa, body) ja enviados com sucesso
    intervalo = 1.0 / args.taxa if args.taxa > 0 else 0.0

    total = {"enviado": 0, "202": 0, "401": 0, "erro": 0}
    por_tipo = {tipo: 0 for tipo in TIPOS}
    inicio = time.monotonic()
    proximo_relatorio = inicio + 1.0

    print(f"enviando {args.taxa:g} req/s para {args.url} (Ctrl+C para parar)")

    try:
        while True:
            if args.segundos and time.monotonic() - inicio >= args.segundos:
                break

            ciclo = time.monotonic()
            empresa = random.choice(empresas)

            sorteio = random.randint(1, 100)
            if args.sem_falhas:
                tipo = "duplicado" if sorteio <= args.pct_duplicado else "novo"
            elif sorteio <= args.pct_falha:
                tipo = "falha"
            elif sorteio <= args.pct_falha + args.pct_duplicado:
                tipo = "duplicado"
            else:
                tipo = "novo"

            if tipo == "duplicado" and pool_duplicados:
                empresa, body = random.choice(pool_duplicados)
            elif tipo == "falha":
                # separators sem espaco: o processador procura a substring exata "falhar":true
                body = json.dumps(
                    {"falhar": True, "id": str(uuid.uuid4())}, separators=(",", ":")
                ).encode()
            else:
                tipo = "novo"
                body = json.dumps(
                    {"pedido": str(uuid.uuid4()), "data": time.strftime("%Y-%m-%dT%H:%M:%SZ")}
                ).encode()

            status = enviar(args.url, args.segredo, empresa, args.erp, args.evento, body)

            total["enviado"] += 1
            por_tipo[tipo] += 1
            if status == 202:
                total["202"] += 1
                if tipo == "novo":
                    pool_duplicados.append((empresa, body))
                    if len(pool_duplicados) > 500:
                        pool_duplicados.pop(0)
            elif status == 401:
                total["401"] += 1
            else:
                total["erro"] += 1

            agora = time.monotonic()
            if agora >= proximo_relatorio:
                decorrido = max(agora - inicio, 0.001)
                print(
                    f"{decorrido:6.0f}s  enviados={total['enviado']:5d} "
                    f"({total['enviado'] / decorrido:5.1f}/s)  202={total['202']:5d} "
                    f"401={total['401']:3d} erro={total['erro']:3d}  "
                    + " ".join(f"{t}={por_tipo[t]}" for t in TIPOS),
                    flush=True,
                )
                proximo_relatorio += 1.0

            espera = intervalo - (time.monotonic() - ciclo)
            if espera > 0:
                time.sleep(espera)
    except KeyboardInterrupt:
        print()

    decorrido = max(time.monotonic() - inicio, 0.001)
    print(
        f"fim: {total['enviado']} enviados em {decorrido:.0f}s "
        f"({total['enviado'] / decorrido:.1f}/s), 202={total['202']}, "
        f"401={total['401']}, erro={total['erro']}"
    )
    print("por tipo: " + ", ".join(f"{t}={por_tipo[t]}" for t in TIPOS))
    return 0


if __name__ == "__main__":
    sys.exit(main())
