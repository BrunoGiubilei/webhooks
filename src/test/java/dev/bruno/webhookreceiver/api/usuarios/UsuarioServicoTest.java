package dev.bruno.webhookreceiver.api.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UsuarioServicoTest {

    @Mock
    private UsuarioRepositorio repositorio;

    private final PasswordEncoder senhas = new BCryptPasswordEncoder();
    private UsuarioServico servico;

    @BeforeEach
    void preparar() {
        servico = new UsuarioServico(repositorio, senhas);
    }

    @Test
    void criarGuardaHashBcryptENuncaASenha() {
        var resumo = new UsuarioResumo(7, "admin", true, List.of("ADMIN"), null, null);
        when(repositorio.criar(eq("admin"), anyString(), eq(true), eq(List.of("ADMIN"))))
                .thenReturn(7L);
        when(repositorio.buscar(7)).thenReturn(Optional.of(resumo));

        assertThat(servico.criar(new PedidoUsuario("admin", "senha-secreta", List.of("ADMIN"), true)))
                .isEqualTo(resumo);

        var hash = ArgumentCaptor.forClass(String.class);
        verify(repositorio).criar(eq("admin"), hash.capture(), eq(true), eq(List.of("ADMIN")));
        assertThat(hash.getValue()).isNotEqualTo("senha-secreta").startsWith("$2");
        assertThat(senhas.matches("senha-secreta", hash.getValue())).isTrue();
    }

    @Test
    void atualizarComSenhaVaziaNaoTrocaOHash() {
        when(repositorio.buscar(7)).thenReturn(Optional.of(
                new UsuarioResumo(7, "admin", true, List.of("ADMIN"), null, null)));

        servico.atualizar(7, new AtualizacaoUsuario("", false, null));

        // hash nulo = repositorio nao mexe na senha
        verify(repositorio).atualizar(7, null, false, null);
    }
}
