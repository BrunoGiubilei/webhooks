package dev.bruno.webhookreceiver;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fallback de navegacao da SPA embutida no jar.
 *
 * <p>O React Router usa a history API: ao recarregar /recebidos o navegador
 * pede esse caminho ao servidor, que nao tem arquivo nem controller para ele.
 * Pedido de NAVEGACAO (GET + Accept text/html) que nao e API nem arquivo
 * recebe o index.html; o JS do bundle decide a rota. Sem a SPA no jar
 * (build sem -Pweb) nada e encaminhado.
 */
@Component
public class EncaminhadorSpa extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain cadeia)
            throws ServletException, IOException {
        if (ehNavegacaoParaSpa(
                        request.getMethod(), request.getRequestURI(), request.getHeader("Accept"))
                && indexExiste()) {
            request.getRequestDispatcher("/index.html").forward(request, response);
            return;
        }
        cadeia.doFilter(request, response);
    }

    /**
     * Decide se o pedido e uma navegacao do navegador para uma rota da SPA.
     * A API (/api), o actuator, a entrada de webhooks, o swagger e arquivos
     * (com ponto no nome) nunca sao encaminhados.
     */
    static boolean ehNavegacaoParaSpa(String metodo, String caminho, String accept) {
        return "GET".equals(metodo)
                && accept != null
                && accept.contains("text/html")
                && !caminho.equals("/api")
                && !caminho.startsWith("/api/")
                && !caminho.startsWith("/actuator")
                && !caminho.startsWith("/webhooks")
                && !caminho.startsWith("/v3/api-docs")
                && !caminho.startsWith("/swagger-ui")
                && !caminho.contains(".");
    }

    private boolean indexExiste() {
        // O index da SPA vive no classpath (static/index.html), nao na raiz do
        // ServletContext: ClassPathResource enxerga dentro do jar.
        return new ClassPathResource("static/index.html").exists();
    }
}
