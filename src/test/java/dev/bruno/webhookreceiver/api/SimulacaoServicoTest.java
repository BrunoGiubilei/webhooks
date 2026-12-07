package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import dev.bruno.webhookreceiver.WebhookProperties;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class SimulacaoServicoTest {

    private HttpServer servidor;
    private final AtomicInteger recebidas = new AtomicInteger();
    private int porta;

    @BeforeEach
    void subirServidor() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        porta = servidor.getAddress().getPort();
        servidor.createContext("/webhooks", troca -> {
            recebidas.incrementAndGet();
            troca.sendResponseHeaders(202, -1);
            troca.close();
        });
        servidor.start();
    }

    @AfterEach
    void derrubarServidor() {
        servidor.stop(0);
    }

    private SimulacaoServico novoSimulador() {
        var props = new WebhookProperties("segredo", new WebhookProperties.Retry(1000, 2), false);
        return new SimulacaoServico(props, new ObjectMapper(), porta);
    }

    @Test
    void enviaParaOProprioWebhooks_eParaSozinhoNoFimDaDuracao() throws Exception {
        var simulador = novoSimulador();
        var estado = simulador.iniciar(new PedidoSimulacao(20, 1, 2, 0, 0, true));
        assertThat(estado.rodando()).isTrue();

        long prazo = System.currentTimeMillis() + 5000;
        while (simulador.estado().rodando() && System.currentTimeMillis() < prazo) {
            Thread.sleep(100);
        }

        var fim = simulador.estado();
        assertThat(fim.rodando()).isFalse();
        assertThat(fim.enviados()).isPositive();
        assertThat(fim.aceitos()).isEqualTo(fim.enviados());
        assertThat(recebidas.get()).isEqualTo((int) fim.enviados());
    }

    @Test
    void segundaSimulacaoEnquantoRoda_retorna409() {
        var simulador = novoSimulador();
        try {
            simulador.iniciar(new PedidoSimulacao(5, 0, 1, 0, 0, true));

            assertThatThrownBy(() -> simulador.iniciar(new PedidoSimulacao(5, 0, 1, 0, 0, true)))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        } finally {
            simulador.parar();
        }
    }

    @Test
    void percentuaisQuePassamDe100_retorna400() {
        var simulador = novoSimulador();
        assertThatThrownBy(() -> simulador.iniciar(new PedidoSimulacao(5, 10, 1, 60, 60, false)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        simulador.parar();
    }
}
