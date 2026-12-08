package dev.bruno.webhookreceiver;

import dev.bruno.webhookreceiver.api.IntegracaoRepositorio;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Resolve o segredo HMAC de cada webhook: primeiro a integracao cadastrada
 * (empresa + ERP); sem cadastro, cai no segredo global se o modo estrito
 * estiver desligado. Modo estrito = so integracao cadastrada entra.
 */
@Service
public class SegredoService {

    private final IntegracaoRepositorio integracoes;
    private final WebhookProperties props;

    public SegredoService(IntegracaoRepositorio integracoes, WebhookProperties props) {
        this.integracoes = integracoes;
        this.props = props;
    }

    public Optional<String> buscar(String empresa, String erp) {
        var daIntegracao = integracoes.segredoAtivo(empresa, erp);
        if (daIntegracao.isPresent()) {
            return daIntegracao;
        }
        return props.exigirIntegracao() ? Optional.empty() : Optional.of(props.segredo());
    }
}
