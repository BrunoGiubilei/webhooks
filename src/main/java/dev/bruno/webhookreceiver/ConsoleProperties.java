package dev.bruno.webhookreceiver;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Usuarios do console, ligados ao prefixo "console" do application.yml.
 * As senhas em texto puro sao default de estudo (env sobrescreve); em
 * producao seriam hash em banco/LDAP ou outro provedor de identidade.
 */
@Validated
@ConfigurationProperties("console")
public record ConsoleProperties(@NotEmpty List<@Valid Usuario> usuarios) {

    public record Usuario(
            @NotBlank String nome,
            @NotBlank String senha,
            @NotEmpty List<String> perfis) {
    }
}
