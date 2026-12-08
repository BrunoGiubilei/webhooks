package dev.bruno.webhookreceiver;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Roteia o evento para o handler certo pelo código do catálogo.
 *
 * <p>Evento sem handler não é erro: registra "sem regra de dominio" e segue
 * (não polui a DLT com evento só ainda não implementado).
 */
@Component
class DespachanteEventos {

    private final Map<String, ProcessadorEvento> porEvento;

    DespachanteEventos(List<ProcessadorEvento> processadores) {
        this.porEvento = processadores.stream()
                .collect(Collectors.toUnmodifiableMap(
                        ProcessadorEvento::evento, Function.identity()));
    }

    String processar(ContextoEvento contexto, String body) {
        var processador = porEvento.get(contexto.evento());
        if (processador == null) {
            System.out.printf("sem regra de dominio: evento=%s empresa=%s erp=%s%n",
                    contexto.evento(), contexto.empresa(), contexto.erp());
            return "sem regra de dominio";
        }
        return processador.processar(contexto, body);
    }
}
