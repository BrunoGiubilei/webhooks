package dev.bruno.webhookreceiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import dev.bruno.webhookreceiver.api.usuarios.UsuarioAutenticacao;
import dev.bruno.webhookreceiver.api.usuarios.UsuarioRepositorio;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@ExtendWith(MockitoExtension.class)
class UsuarioDetalhesServiceTest {

    @Mock
    private UsuarioRepositorio usuarios;

    private UsuarioDetalhesService servico;

    @BeforeEach
    void preparar() {
        servico = new UsuarioDetalhesService(usuarios);
    }

    @Test
    void carregaNomeHashEPerfisDoBanco() {
        when(usuarios.buscarPorNome("admin")).thenReturn(Optional.of(
                new UsuarioAutenticacao("admin", "$2a$10$hash", true, List.of("ADMIN", "OPERADOR"))));

        var detalhes = servico.loadUserByUsername("admin");

        assertThat(detalhes.getUsername()).isEqualTo("admin");
        assertThat(detalhes.getPassword()).isEqualTo("$2a$10$hash");
        assertThat(detalhes.isEnabled()).isTrue();
        assertThat(detalhes.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_ADMIN", "ROLE_OPERADOR");
    }

    @Test
    void usuarioInativoFicaDesabilitado() {
        when(usuarios.buscarPorNome("operador")).thenReturn(Optional.of(
                new UsuarioAutenticacao("operador", "$2a$10$hash", false, List.of("OPERADOR"))));

        var detalhes = servico.loadUserByUsername("operador");

        assertThat(detalhes.isEnabled()).isFalse();
    }

    @Test
    void usuarioDesconhecidoEstouraUsernameNotFound() {
        when(usuarios.buscarPorNome("ninguem")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servico.loadUserByUsername("ninguem"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("ninguem");
    }
}
