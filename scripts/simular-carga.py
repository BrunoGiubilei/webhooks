#!/usr/bin/env python3
"""Simula chamadas de webhook assinadas, como se fosse o ERP em producao.

Gera tres tipos de trafego, para exercitar os tres resultados da metrica:

  novo        -> 202, status 3 (sucesso)
  duplicado   -> 202, status 5 (mesmo body reenviado: duplicado de negocio)
  falha       -> 202, status 4 depois dos retries + mensagem na DLT

Uso:
    ./scripts/simular-carga.py --taxa 10 --segundos 60
    ./scripts/simular-carga.py --taxa 300 --threads 8 --segundos 30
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
import threading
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
    except urllib.error.URLError:
        return -1  # aplicacao fora do ar
    except Exception:
        return -2


class Estatisticas:
    """Contadores compartilhados entre as threads (uma thread principal imprime)."""

    def __init__(self):
        self._lock = threading.Lock()
        self.enviado = 0
        self.ok = 0
        self.unauth = 0
        self.erro = 0
        self.por_tipo = {tipo: 0 for tipo in TIPOS}

    def registrar(self, tipo: str, status: int) -> None:
        with self._lock:
            self.enviado += 1
            self.por_tipo[tipo] += 1
            if status == 202:
                self.ok += 1
            elif status == 401:
                self.unauth += 1
            else:
                self.erro += 1

    def retrato(self):
        with self._lock:
            return self.enviado, self.ok, self.unauth, self.erro, dict(self.por_tipo)


class PoolDuplicados:
    """Bodies ja aceitos, usados para gerar duplicata de negocio."""

    def __init__(self, limite: int = 500):
        self._lock = threading.Lock()
        self._itens = []
        self._limite = limite

    def adicionar(self, empresa: str, body: bytes) -> None:
        with self._lock:
            self._itens.append((empresa, body))
            if len(self._itens) > self._limite:
                self._itens.pop(0)

    def sortear(self):
        with self._lock:
            return random.choice(self._itens) if self._itens else None


def escolher_tipo(args) -> str:
    sorteio = random.randint(1, 100)
    if args.sem_falhas:
        return "duplicado" if sorteio <= args.pct_duplicado else "novo"
    if sorteio <= args.pct_falha:
        return "falha"
    if sorteio <= args.pct_falha + args.pct_duplicado:
        return "duplicado"
    return "novo"


def trabalhar(args, empresas, pool, estatisticas, parar) -> None:
    taxa_por_thread = args.taxa / args.threads
    intervalo = 1.0 / taxa_por_thread if taxa_por_thread > 0 else 0.0

    while not parar.is_set():
        ciclo = time.monotonic()
        empresa = random.choice(empresas)
        tipo = escolher_tipo(args)

        if tipo == "duplicado":
            sorteado = pool.sortear()
            if sorteado is not None:
                empresa, body = sorteado
            else:
                tipo = "novo"
                body = json.dumps(
                    {"pedido": str(uuid.uuid4()), "data": time.strftime("%Y-%m-%dT%H:%M:%SZ")}
                ).encode()
        elif tipo == "falha":
            # separators sem espaco: o processador procura a substring exata "falhar":true
            body = json.dumps(
                {"falhar": True, "id": str(uuid.uuid4())}, separators=(",", ":")
            ).encode()
        else:
            body = json.dumps(
                {"pedido": str(uuid.uuid4()), "data": time.strftime("%Y-%m-%dT%H:%M:%SZ")}
            ).encode()

        status = enviar(args.url, args.segredo, empresa, args.erp, args.evento, body)
        estatisticas.registrar(tipo, status)

        if status == 202 and tipo == "novo":
            pool.adicionar(empresa, body)

        espera = intervalo - (time.monotonic() - ciclo)
        if espera > 0:
            parar.wait(espera)


def main() -> int:
    parser = argparse.ArgumentParser(description="Simula carga de webhooks assinados")
    parser.add_argument("--url", default="http://localhost:8080/webhooks")
    parser.add_argument("--segredo", default="troque-isto")
    parser.add_argument("--taxa", type=float, default=10.0, help="requisicoes por segundo (total)")
    parser.add_argument("--threads", type=int, default=1, help="threads concorrentes")
    parser.add_argument("--segundos", type=int, default=60, help="0 = roda ate Ctrl+C")
    parser.add_argument("--empresas", type=int, default=3, help="quantidade de empresas")
    parser.add_argument("--evento", default="VENDAS")
    parser.add_argument("--erp", default="erp-exemplo")
    parser.add_argument("--pct-duplicado", type=int, default=13)
    parser.add_argument("--pct-falha", type=int, default=2)
    parser.add_argument("--sem-falhas", action="store_true", help="nao envia eventos que falham")
    parser.add_argument("--semente", type=int, default=None, help="semente do random")
    args = parser.parse_args()

    if args.semente is not None:
        random.seed(args.semente)
    args.threads = max(1, args.threads)

    empresas = [f"empresa{chr(ord('A') + i)}" for i in range(max(1, args.empresas))]
    pool = PoolDuplicados()
    estatisticas = Estatisticas()
    parar = threading.Event()

    print(
        f"enviando {args.taxa:g} req/s ({args.threads} thread(s)) para {args.url} "
        "(Ctrl+C para parar)"
    )

    threads = [
        threading.Thread(target=trabalhar, args=(args, empresas, pool, estatisticas, parar))
        for _ in range(args.threads)
    ]
    inicio = time.monotonic()
    for thread in threads:
        thread.start()

    try:
        while True:
            time.sleep(1)
            enviado, ok, unauth, erro, por_tipo = estatisticas.retrato()
            decorrido = max(time.monotonic() - inicio, 0.001)
            print(
                f"{decorrido:6.0f}s  enviados={enviado:6d} ({enviado / decorrido:6.1f}/s)  "
                f"202={ok:6d} 401={unauth:3d} erro={erro:4d}  "
                + " ".join(f"{t}={por_tipo[t]}" for t in TIPOS),
                flush=True,
            )
            if args.segundos and decorrido >= args.segundos:
                break
    except KeyboardInterrupt:
        print()
    finally:
        parar.set()
        for thread in threads:
            thread.join(timeout=15)

    enviado, ok, unauth, erro, por_tipo = estatisticas.retrato()
    decorrido = max(time.monotonic() - inicio, 0.001)
    print(
        f"fim: {enviado} enviados em {decorrido:.0f}s ({enviado / decorrido:.1f}/s), "
        f"202={ok}, 401={unauth}, erro={erro}"
    )
    print("por tipo: " + ", ".join(f"{t}={por_tipo[t]}" for t in TIPOS))
    return 0


if __name__ == "__main__":
    sys.exit(main())
