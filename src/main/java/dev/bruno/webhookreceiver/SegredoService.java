package dev.bruno.webhookreceiver;

import dev.bruno.webhookreceiver.api.ClienteRepositorio;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Resolve o segredo HMAC de cada webhook: primeiro o cliente cadastrado
 * (empresa + ERP); sem cadastro, cai no segredo global se o modo estrito
 * estiver desligado. Modo estrito = so cliente cadastrado entra.
 */
@Service
public class SegredoService {

    private final ClienteRepositorio clientes;
    private final WebhookProperties props;

    public SegredoService(ClienteRepositorio clientes, WebhookProperties props) {
        this.clientes = clientes;
        this.props = props;
    }

    public Optional<String> buscar(String empresa, String erp) {
        var doCliente = clientes.segredoAtivo(empresa, erp);
        if (doCliente.isPresent()) {
            return doCliente;
        }
        return props.exigirCliente() ? Optional.empty() : Optional.of(props.segredo());
    }
}
