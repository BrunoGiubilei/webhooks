package dev.bruno.webhookreceiver.api;

import java.time.Instant;

/** Retrato da simulacao: contadores acumulados e se ainda esta rodando. */
public record EstadoSimulacao(
        boolean rodando,
        long enviados,
        long aceitos,
        long erros,
        Instant inicio,
        PedidoSimulacao parametros) {
}
