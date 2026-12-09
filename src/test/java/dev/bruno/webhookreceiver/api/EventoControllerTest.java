package dev.bruno.webhookreceiver.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class EventoControllerTest {

    @Mock
    private EventoRepositorio repositorio;

    private EventoController controller;

    @BeforeEach
    void preparar() {
        controller = new EventoController(repositorio);
    }

    @Test
    void statusForaDaFaixa_retorna400_semConsultarBanco() {
        assertThatThrownBy(() -> controller.listar(List.of(3, 9), null, null, null, null, 100, 0))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(repositorio);
    }

    @Test
    void limiteOuOffsetInvalido_retorna400() {
        assertThatThrownBy(() -> controller.listar(null, null, null, null, null, 0, 0))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.listar(null, null, null, null, null, 100, -1))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repositorio);
    }

    @Test
    void textoEmBrancoViraNuloNoFiltro() {
        when(repositorio.listar(any()))
                .thenReturn(new RespostaEventos(List.of(), 0, 100, 0));

        controller.listar(null, "  ", null, "", "  falha  ", 100, 0);

        var captor = ArgumentCaptor.forClass(FiltroEventos.class);
        verify(repositorio).listar(captor.capture());
        assertThat(captor.getValue().empresa()).isNull();
        assertThat(captor.getValue().evento()).isNull();
        assertThat(captor.getValue().texto()).isEqualTo("falha");
    }

    @Test
    void opcoesDelegamParaORepositorio() {
        var esperado = new OpcoesEventos(
                List.of("empresa-exemplo"), List.of("erp-exemplo"), List.of("VENDAS"),
                List.of(new OpcaoIntegracao("empresa-exemplo", "erp-exemplo")));
        when(repositorio.opcoes()).thenReturn(esperado);

        assertThat(controller.opcoes()).isEqualTo(esperado);
    }

    @Test
    void eventoInexistente_retorna404() {
        when(repositorio.detalhar(7)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.detalhar(7))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        erro -> assertThat(erro.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
