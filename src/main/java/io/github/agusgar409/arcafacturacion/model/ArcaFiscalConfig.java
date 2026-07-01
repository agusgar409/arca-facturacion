package io.github.agusgar409.arcafacturacion.model;

import io.github.agusgar409.arcafacturacion.crypto.AesGcmAttributeConverter;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import io.github.agusgar409.arcafacturacion.model.enums.CondicionIva;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Configuración fiscal de un tenant para facturar electrónicamente ante ARCA.
 *
 * <p>Cada tenant tiene <em>como máximo una</em> configuración (restricción UNIQUE en
 * {@code tenant_id}). El certificado X.509 y su clave privada se almacenan
 * <strong>cifrados con AES-256-GCM</strong> en reposo mediante {@link AesGcmAttributeConverter};
 * la base de datos nunca ve el valor en claro.</p>
 *
 * <p>{@code tenantId} es un identificador opaco para la librería: el host decide qué representa
 * (el id de su propio restaurante/comercio/cuenta) — esta librería no tiene ninguna FK hacia
 * tablas del host.</p>
 *
 * <p>La {@link #condicionIva} determina el tipo de comprobante y el desglose de IVA, y
 * {@link #environment} indica si se opera contra homologación o producción (URLs y
 * certificados distintos).</p>
 */
@Entity
@Table(
    name = "arca_fiscal_configs",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_arca_fiscal_configs_tenant",
        columnNames = "tenant_id"
    )
)
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ArcaFiscalConfig {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(updatable = false, nullable = false)
    private UUID id;

    /** Identificador del tenant dueño de la configuración, opaco para la librería. */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** CUIT del emisor (sin guiones), p. ej. {@code 20123456786}. */
    @Column(nullable = false, length = 13)
    private String cuit;

    /** Condición frente al IVA del emisor; define tipo de comprobante y desglose. */
    @Enumerated(EnumType.STRING)
    @Column(name = "condicion_iva", nullable = false, length = 30)
    private CondicionIva condicionIva;

    /** Punto de venta habilitado para web services (distinto del de controlador fiscal). */
    @Column(name = "punto_venta", nullable = false)
    private Integer puntoVenta;

    /** Certificado X.509 en formato PEM, cifrado con AES-256-GCM. */
    @Convert(converter = AesGcmAttributeConverter.class)
    @Column(name = "certificate_pem", nullable = false, columnDefinition = "text")
    private String certificatePem;

    /** Clave privada en formato PEM, cifrada con AES-256-GCM. */
    @Convert(converter = AesGcmAttributeConverter.class)
    @Column(name = "private_key_pem", nullable = false, columnDefinition = "text")
    private String privateKeyPem;

    /** Entorno de ARCA (homologación o producción). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ArcaEnvironment environment = ArcaEnvironment.HOMOLOGACION;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // -------------------------------------------------------------------------
    // Métodos de dominio
    // -------------------------------------------------------------------------

    /**
     * Actualiza los datos fiscales y credenciales tras una reconfiguración.
     *
     * @param cuit           CUIT del emisor (sin guiones)
     * @param condicionIva   condición frente al IVA
     * @param puntoVenta     punto de venta de web services
     * @param certificatePem certificado X.509 PEM (sin cifrar; el converter lo cifra al persistir)
     * @param privateKeyPem  clave privada PEM (sin cifrar)
     * @param environment    entorno de ARCA
     */
    public void actualizar(String cuit, CondicionIva condicionIva, Integer puntoVenta,
                           String certificatePem, String privateKeyPem, ArcaEnvironment environment) {
        this.cuit = cuit;
        this.condicionIva = condicionIva;
        this.puntoVenta = puntoVenta;
        this.certificatePem = certificatePem;
        this.privateKeyPem = privateKeyPem;
        this.environment = environment;
    }
}
