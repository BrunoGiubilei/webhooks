package dev.bruno.webhookreceiver.api;

import dev.bruno.webhookreceiver.ServicoRecebimento;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Simulador de carga do console: um agendador gera eventos e os publica pelo
 * mesmo {@link ServicoRecebimento} do receptor (resolve o segredo da integração,
 * assina e manda no Kafka) em vez de chamar o próprio /webhooks por HTTP.
 *
 * <p>Uma simulação por vez. O agendador é de thread única: acima da taxa que
 * uma publicação local aguenta, o período vira o mínimo e a taxa efetiva
 * satura (o próprio estado mostra enviados/s).
 */
@Service
public class SimulacaoServico {

    private static final String ERP = "erp-exemplo";
    private static final String EVENTO = "VENDAS";
    private static final int TAMANHO_POOL_DUPLICADOS = 500;

    private final ObjectMapper json;
    private final ServicoRecebimento recebimento;
    private final Object lock = new Object();
    private final AtomicLong enviados = new AtomicLong();
    private final AtomicLong aceitos = new AtomicLong();
    private final AtomicLong erros = new AtomicLong();
    private final Deque<Duplicado> duplicados = new ArrayDeque<>();
    private final Random random = new Random();

    private volatile PedidoSimulacao parametros;
    private volatile Instant inicio;
    private ScheduledExecutorService executor;
    private ScheduledFuture<?> tarefa;

    public SimulacaoServico(ObjectMapper json, ServicoRecebimento recebimento) {
        this.json = json;
        this.recebimento = recebimento;
    }

    public EstadoSimulacao iniciar(PedidoSimulacao pedido) {
        if (pedido.percentualFalha() + pedido.percentualDuplicado() > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "percentualFalha + percentualDuplicado nao pode passar de 100");
        }
        synchronized (lock) {
            if (executor != null && !executor.isShutdown()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "ja existe simulacao rodando");
            }
            enviados.set(0);
            aceitos.set(0);
            erros.set(0);
            synchronized (duplicados) {
                duplicados.clear();
            }
            parametros = pedido;
            inicio = Instant.now();

            executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                var thread = new Thread(runnable, "simulador-webhooks");
                thread.setDaemon(true);
                return thread;
            });
            long periodoMs = Math.max(1, 1000 / pedido.taxa());
            tarefa = executor.scheduleAtFixedRate(this::disparar, 0, periodoMs, TimeUnit.MILLISECONDS);
            return estado();
        }
    }

    public EstadoSimulacao parar() {
        synchronized (lock) {
            if (tarefa != null) {
                tarefa.cancel(false);
                tarefa = null;
            }
            if (executor != null) {
                executor.shutdown();
                executor = null;
            }
        }
        return estado();
    }

    public EstadoSimulacao estado() {
        synchronized (lock) {
            boolean rodando = executor != null && !executor.isShutdown();
            return new EstadoSimulacao(
                    rodando, enviados.get(), aceitos.get(), erros.get(), inicio, parametros);
        }
    }

    @PreDestroy
    public void encerrar() {
        parar();
    }

    private void disparar() {
        var pedido = parametros;
        if (pedido == null) {
            return;
        }
        try {
            if (pedido.duracaoSegundos() > 0 && inicio != null
                    && Duration.between(inicio, Instant.now()).toSeconds() >= pedido.duracaoSegundos()) {
                parar();
                return;
            }

            String empresa = "empresa" + (char) ('A' + random.nextInt(pedido.empresas()));
            String body;
            boolean guardarNoPool;
            int sorteio = random.nextInt(100);
            int falha = pedido.semFalhas() ? 0 : pedido.percentualFalha();
            if (sorteio < falha) {
                body = corpoFalha();
                guardarNoPool = false;
            } else if (sorteio < falha + pedido.percentualDuplicado()) {
                var sorteado = sortearDuplicado();
                if (sorteado != null) {
                    empresa = sorteado.empresa();
                    body = sorteado.body();
                    guardarNoPool = false;
                } else {
                    body = corpoNovo();
                    guardarNoPool = true;
                }
            } else {
                body = corpoNovo();
                guardarNoPool = true;
            }

            var resultado = recebimento.enviar(empresa, ERP, EVENTO, body);

            enviados.incrementAndGet();
            if (resultado == ServicoRecebimento.Resultado.ACEITO) {
                aceitos.incrementAndGet();
                if (guardarNoPool) {
                    guardarDuplicado(empresa, body);
                }
            } else {
                erros.incrementAndGet();
            }
        } catch (Exception erro) {
            enviados.incrementAndGet();
            erros.incrementAndGet();
        }
    }

    private String corpoNovo() {
        return serializar(Map.of(
                "pedido", UUID.randomUUID().toString(),
                "data", Instant.now().toString()));
    }

    private String corpoFalha() {
        // compacto de proposito: o ProcessadorWebhook procura a substring "falhar":true
        return serializar(Map.of("falhar", true, "id", UUID.randomUUID().toString()));
    }

    private String serializar(Map<String, ?> corpo) {
        try {
            return json.writeValueAsString(corpo);
        } catch (Exception erro) {
            throw new IllegalStateException("nao consegui serializar o body da simulacao", erro);
        }
    }

    private Duplicado sortearDuplicado() {
        synchronized (duplicados) {
            if (duplicados.isEmpty()) {
                return null;
            }
            int indice = random.nextInt(duplicados.size());
            var iterador = duplicados.iterator();
            for (int i = 0; i < indice; i++) {
                iterador.next();
            }
            return iterador.next();
        }
    }

    private void guardarDuplicado(String empresa, String body) {
        synchronized (duplicados) {
            duplicados.addLast(new Duplicado(empresa, body));
            while (duplicados.size() > TAMANHO_POOL_DUPLICADOS) {
                duplicados.removeFirst();
            }
        }
    }

    private record Duplicado(String empresa, String body) {
    }
}
