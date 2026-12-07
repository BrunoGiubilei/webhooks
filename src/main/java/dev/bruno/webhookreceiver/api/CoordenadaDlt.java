package dev.bruno.webhookreceiver.api;

/** Identidade de uma mensagem na DLT: particao e offset (Kafka nao tem id). */
public record CoordenadaDlt(int particao, long offset) {

    public static CoordenadaDlt parse(String id) {
        String[] partes = id == null ? new String[0] : id.split("-", 2);
        if (partes.length != 2) {
            throw new IllegalArgumentException("id invalido: use <particao>-<offset>, recebido: " + id);
        }
        try {
            return new CoordenadaDlt(Integer.parseInt(partes[0]), Long.parseLong(partes[1]));
        } catch (NumberFormatException erro) {
            throw new IllegalArgumentException("id invalido: use <particao>-<offset>, recebido: " + id);
        }
    }

    @Override
    public String toString() {
        return particao + "-" + offset;
    }
}
