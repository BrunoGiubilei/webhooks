package dev.bruno.webhookreceiver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Assinatura HMAC-SHA256 usada pelo receptor e pelo simulador.
 * Fonte unica da formula: controller de entrada e console assinam igual.
 *
 * <p>Duas versões convivem durante a migração:
 * <ul>
 *   <li><b>v1</b> (legada): assina só o body;</li>
 *   <li><b>v2</b>: assina empresa, ERP, evento, timestamp e body, nessa ordem,
 *       separados por {@code \n}. Os identificadores entram porque são eles que
 *       decidem o roteamento e a deduplicação; o timestamp entra para permitir
 *       janela anti-replay. Header HTTP não carrega CR/LF e o body vai por
 *       último, então a concatenação não é ambígua.</li>
 * </ul>
 */
public final class AssinaturaHmac {

    private AssinaturaHmac() {
    }

    /** v1: HMAC só do body. Mantida para integrações antigas durante a transição. */
    public static String assinar(String segredo, String body) throws GeneralSecurityException {
        return hmac(segredo, body);
    }

    /** v2: HMAC do conteúdo canônico (empresa, ERP, evento, timestamp e body). */
    public static String assinar(String segredo, String empresa, String erp, String evento,
            long timestamp, String body) throws GeneralSecurityException {
        return hmac(segredo, conteudoAssinado(empresa, erp, evento, timestamp, body));
    }

    /** Conteúdo canônico da v2; público para o teste provar a fórmula por partes. */
    public static String conteudoAssinado(String empresa, String erp, String evento,
            long timestamp, String body) {
        return empresa + "\n" + erp + "\n" + evento + "\n" + timestamp + "\n" + body;
    }

    private static String hmac(String segredo, String conteudo) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(segredo.getBytes(UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(conteudo.getBytes(UTF_8)));
    }
}
