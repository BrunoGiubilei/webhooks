package dev.bruno.webhookreceiver.api.cadastros;

import java.time.OffsetDateTime;

/** Evento do catalogo (nao confundir com EventoResumo, que e uma linha de webhook). */
public record EventoCatalogoResumo(
        long id,
        String codigo,
        String nome,
        String descricao,
        boolean ativo,
        OffsetDateTime criadoEm) {
}
