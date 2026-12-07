package dev.bruno.webhookreceiver.api;

import java.util.Map;

/** Contagem por status: o mesmo status 1-5 do banco, com total geral. */
public record ResumoStatus(Map<Integer, Long> porStatus, long total) {
}
