package dev.bruno.webhookreceiver;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Seguranca do console: HTTP Basic sem sessao (o Streamlit manda o mesmo
 * usuario/senha em cada chamada), dois perfis e o /webhooks aberto porque a
 * autenticacao dele e o HMAC.
 *
 * <p>Os usuarios vem do banco ({@link UsuarioDetalhesService}, senha BCrypt).
 * Basic sem TLS so serve para estudo local: em producao o console tem que
 * estar atras de HTTPS.
 */
@Configuration
@EnableWebSecurity
public class SegurancaConfig {

    @Bean
    SecurityFilterChain cadeia(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sessao ->
                        sessao.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(autoriza -> autoriza
                        .requestMatchers("/api/integracoes/**").hasRole("ADMIN")
                        .requestMatchers("/api/usuarios/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/cadastros/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/cadastros/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/produtos/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/produtos/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/clientes-finais/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/clientes-finais/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/dlt/*/reprocessar").hasRole("ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .httpBasic(Customizer.withDefaults());
        return http.build();
    }

    @Bean
    PasswordEncoder senhas() {
        return new BCryptPasswordEncoder();
    }
}
