package dev.bruno.webhookreceiver.api;

import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Quem esta autenticado e com quais perfis: o console usa para montar a navegacao. */
@RestController
@RequestMapping("/api/sessao")
public class SessaoController {

    @GetMapping
    public Sessao atual(Authentication autenticacao) {
        List<String> perfis = autenticacao.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(autoridade -> autoridade.startsWith("ROLE_"))
                .map(autoridade -> autoridade.substring("ROLE_".length()))
                .sorted()
                .toList();
        return new Sessao(autenticacao.getName(), perfis);
    }

    public record Sessao(String usuario, List<String> perfis) {
    }
}
