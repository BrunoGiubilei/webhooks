package dev.bruno.webhookreceiver;

import dev.bruno.webhookreceiver.api.usuarios.UsuarioRepositorio;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Login do console lendo do banco (tabela usuario): substitui a lista em
 * memoria que vinha do application.yml. A senha guardada é BCrypt e quem
 * compara com a digitada é o PasswordEncoder configurado no SegurancaConfig.
 */
@Service
public class UsuarioDetalhesService implements UserDetailsService {

    private final UsuarioRepositorio usuarios;

    public UsuarioDetalhesService(UsuarioRepositorio usuarios) {
        this.usuarios = usuarios;
    }

    @Override
    public UserDetails loadUserByUsername(String nome) throws UsernameNotFoundException {
        var usuario = usuarios.buscarPorNome(nome)
                .orElseThrow(() -> new UsernameNotFoundException("usuario nao encontrado: " + nome));
        return User.withUsername(usuario.nome())
                .password(usuario.senhaHash())
                .disabled(!usuario.ativo())
                .roles(usuario.perfis().toArray(String[]::new))
                .build();
    }
}
