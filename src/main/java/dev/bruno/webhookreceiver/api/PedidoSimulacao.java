package dev.bruno.webhookreceiver.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Parametros da simulacao de carga disparada pelo console. */
public record PedidoSimulacao(
        @Min(1) @Max(200) int taxa,
        @Min(0) @Max(3600) int duracaoSegundos,
        @Min(1) @Max(20) int empresas,
        @Min(0) @Max(100) int percentualFalha,
        @Min(0) @Max(100) int percentualDuplicado,
        boolean semFalhas) {
}
