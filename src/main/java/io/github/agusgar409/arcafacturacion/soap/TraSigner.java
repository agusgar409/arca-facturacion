package io.github.agusgar409.arcafacturacion.soap;

import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.bouncycastle.util.Store;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.StringReader;
import java.security.PrivateKey;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Construye y firma el TRA (Ticket de Requerimiento de Acceso) que exige el WSAA de ARCA.
 *
 * <p>El TRA es un XML que se firma en formato <strong>CMS/PKCS#7</strong> con el certificado
 * del contribuyente y su clave privada, y se envía codificado en Base64 al método
 * {@code loginCms}. El JDK no provee firma CMS de forma nativa, por eso se usa BouncyCastle.</p>
 */
@Component
public class TraSigner {

    private static final Logger log = LoggerFactory.getLogger(TraSigner.class);

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    /** Validez del TRA: ventana corta, solo para autenticarse y obtener el TA. */
    private static final long TRA_VALIDITY_MINUTES = 10;

    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    /**
     * Genera el XML del TRA para el servicio dado.
     *
     * @param service nombre del web service de destino (p. ej. {@code wsfe})
     * @return el XML del {@code loginTicketRequest}
     */
    public String buildTra(String service) {
        OffsetDateTime now = OffsetDateTime.now(ZoneId.of("America/Argentina/Buenos_Aires"));
        long uniqueId = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <loginTicketRequest version="1.0">
                  <header>
                    <uniqueId>%d</uniqueId>
                    <generationTime>%s</generationTime>
                    <expirationTime>%s</expirationTime>
                  </header>
                  <service>%s</service>
                </loginTicketRequest>
                """.formatted(
                        uniqueId,
                        now.minusMinutes(TRA_VALIDITY_MINUTES).format(ISO),
                        now.plusMinutes(TRA_VALIDITY_MINUTES).format(ISO),
                        service);
    }

    /**
     * Firma el TRA en formato CMS/PKCS#7 y lo devuelve codificado en Base64, listo para
     * enviarse a {@code loginCms}.
     *
     * @param traXml         XML del TRA (ver {@link #buildTra(String)})
     * @param certificatePem certificado X.509 en formato PEM
     * @param privateKeyPem  clave privada en formato PEM
     * @return el CMS firmado (DER) codificado en Base64
     * @throws ArcaBusinessException si el certificado/clave son inválidos o falla la firma
     */
    public String signTra(String traXml, String certificatePem, String privateKeyPem) {
        try {
            X509Certificate certificate = loadCertificate(certificatePem);
            PrivateKey privateKey = loadPrivateKey(privateKeyPem);

            ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA")
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                    .build(privateKey);

            CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
            generator.addSignerInfoGenerator(
                    new JcaSignerInfoGeneratorBuilder(
                            new JcaDigestCalculatorProviderBuilder()
                                    .setProvider(BouncyCastleProvider.PROVIDER_NAME).build())
                            .build(signer, certificate));

            List<X509Certificate> certList = new ArrayList<>();
            certList.add(certificate);
            Store<?> certStore = new JcaCertStore(certList);
            generator.addCertificates(certStore);

            CMSProcessableByteArray content =
                    new CMSProcessableByteArray(traXml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            CMSSignedData signedData = generator.generate(content, true);

            return Base64.getEncoder().encodeToString(signedData.getEncoded());
        } catch (ArcaBusinessException e) {
            throw e;
        } catch (Exception e) {
            // No se propaga e.getMessage() al cliente: podría incluir detalle del material criptográfico.
            log.error("Falló la firma del TRA para ARCA: {}", e.toString());
            throw new ArcaBusinessException("No se pudo firmar el TRA para ARCA");
        }
    }

    // -------------------------------------------------------------------------
    // Carga de PEM
    // -------------------------------------------------------------------------

    private X509Certificate loadCertificate(String certificatePem) {
        try (PEMParser parser = new PEMParser(new StringReader(certificatePem))) {
            Object obj = parser.readObject();
            if (!(obj instanceof X509CertificateHolder holder)) {
                throw new ArcaBusinessException("El certificado de ARCA no tiene un formato PEM válido");
            }
            return new JcaX509CertificateConverter()
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                    .getCertificate(holder);
        } catch (ArcaBusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Falló la lectura del certificado de ARCA: {}", e.toString());
            throw new ArcaBusinessException("No se pudo leer el certificado de ARCA: formato inválido");
        }
    }

    private PrivateKey loadPrivateKey(String privateKeyPem) {
        try (PEMParser parser = new PEMParser(new StringReader(privateKeyPem))) {
            Object obj = parser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter()
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME);
            if (obj instanceof PEMKeyPair pemKeyPair) {
                return converter.getPrivateKey(pemKeyPair.getPrivateKeyInfo());
            }
            if (obj instanceof PrivateKeyInfo privateKeyInfo) {
                return converter.getPrivateKey(privateKeyInfo);
            }
            throw new ArcaBusinessException("La clave privada de ARCA no tiene un formato PEM válido");
        } catch (ArcaBusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Falló la lectura de la clave privada de ARCA: {}", e.toString());
            throw new ArcaBusinessException("No se pudo leer la clave privada de ARCA: formato inválido");
        }
    }
}
