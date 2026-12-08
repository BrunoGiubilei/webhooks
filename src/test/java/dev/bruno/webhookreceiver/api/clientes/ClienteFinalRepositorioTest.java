package dev.bruno.webhookreceiver.api.clientes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Upsert do evento x cadastro do console, no Postgres de verdade. */
@SpringBootTest
class ClienteFinalRepositorioTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ClienteFinalRepositorio repositorio;

    private long empresaId;

    @BeforeEach
    void preparar() {
        empresaId = jdbc.queryForObject(
                "INSERT INTO empresa (nome) VALUES (?) RETURNING id", Long.class,
                "TesteClienteFinal_" + UUID.randomUUID().toString().substring(0, 8));
    }

    @AfterEach
    void limpar() {
        jdbc.update("DELETE FROM cliente_final WHERE empresa_id = ?", empresaId);
        jdbc.update("DELETE FROM empresa WHERE id = ?", empresaId);
    }

    @Test
    void eventoNaoSobrescreveCadastroPromovidoNoConsole() {
        long id = repositorio.registrar(empresaId, "52998224725", "Fulano", "ERP-1");
        assertThat(repositorio.buscar(id).orElseThrow().status()).isEqualTo("PROVISORIO");

        repositorio.atualizar(id, new AtualizacaoClienteFinal("Fulano Oficial", "ATIVO"));
        long mesmoId = repositorio.registrar(empresaId, "52998224725", "Nome vindo do ERP", "ERP-1");

        var cliente = repositorio.buscar(mesmoId).orElseThrow();
        assertThat(mesmoId).isEqualTo(id);
        assertThat(cliente.nome()).isEqualTo("Fulano Oficial");
        assertThat(cliente.status()).isEqualTo("ATIVO");
        assertThat(repositorio.buscarPorExterno(empresaId, "ERP-1")).contains(id);
    }

    @Test
    void criarComDocumentoInvalido_retorna400() {
        assertThatThrownBy(() -> repositorio.criar(
                new PedidoClienteFinal(empresaId, "111.111.111-11", "Fulano", null, null)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST));
    }

    @Test
    void criarDuplicado_retorna409() {
        repositorio.criar(new PedidoClienteFinal(
                empresaId, "529.982.247-25", "Fulano", null, "ATIVO"));

        assertThatThrownBy(() -> repositorio.criar(new PedidoClienteFinal(
                empresaId, "52998224725", "Outro nome", null, null)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> erro.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT));
    }
}
