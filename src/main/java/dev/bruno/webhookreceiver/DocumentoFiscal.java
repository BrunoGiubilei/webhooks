package dev.bruno.webhookreceiver;

/**
 * Normalizacao e validacao de CPF/CNPJ.
 *
 * <p>O documento identifica o cliente final dentro de uma empresa. A regra
 * fica na aplicacao porque precisa dos digitos verificadores; o banco so
 * garante o formato (11 ou 14 digitos).
 */
public final class DocumentoFiscal {

    private DocumentoFiscal() {
    }

    /** Remove pontuacao (pontos, barra, hifen); {@code null} continua {@code null}. Nao valida. */
    public static String normalizar(String bruto) {
        return bruto == null ? null : bruto.replaceAll("[^0-9]", "");
    }

    /**
     * {@code true} para CPF (11 digitos) ou CNPJ (14) com digitos verificadores
     * corretos. Sequencias repetidas (111... , 000...) sao rejeitadas: passam
     * na conta mas nao sao documentos reais.
     */
    public static boolean valido(String digitos) {
        if (digitos == null || digitos.length() < 11) {
            return false;
        }
        if (digitos.chars().distinct().count() == 1) {
            return false;
        }
        return switch (digitos.length()) {
            case 11 -> cpfValido(digitos);
            case 14 -> cnpjValido(digitos);
            default -> false;
        };
    }

    private static boolean cpfValido(String cpf) {
        for (int posicao = 9; posicao < 11; posicao++) {
            int soma = 0;
            for (int i = 0; i < posicao; i++) {
                soma += (cpf.charAt(i) - '0') * (posicao + 1 - i);
            }
            int resto = soma % 11;
            int digito = resto < 2 ? 0 : 11 - resto;
            if (digito != cpf.charAt(posicao) - '0') {
                return false;
            }
        }
        return true;
    }

    private static boolean cnpjValido(String cnpj) {
        int[] pesos1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] pesos2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        return cnpj.charAt(12) - '0' == digito(cnpj, pesos1)
                && cnpj.charAt(13) - '0' == digito(cnpj, pesos2);
    }

    private static int digito(String base, int[] pesos) {
        int soma = 0;
        for (int i = 0; i < pesos.length; i++) {
            soma += (base.charAt(i) - '0') * pesos[i];
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }
}
