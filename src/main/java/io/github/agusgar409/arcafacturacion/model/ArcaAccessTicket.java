package io.github.agusgar409.arcafacturacion.model;

import io.github.agusgar409.arcafacturacion.crypto.AesGcmAttributeConverter;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Cache del Ticket de Acceso (TA) que devuelve el WSAA de ARCA al autenticarse.
 *
 * <p>El TA contiene un {@code token} y un {@code sign} con una validez de <strong>12 horas</strong>.
 * ARCA <em>rechaza</em> una nueva solicitud de TA si el anterior sigue vigente, así que hay que
 * cachearlo y reusarlo hasta que expire. Se guarda uno por tenant y servicio (p. ej. {@code wsfe}).</p>
 *
 * <p>{@code token} y {@code sign} se almacenan cifrados con AES-256-GCM mediante
 * {@link AesGcmAttributeConverter}.</p>
 */
@Entity
@Table(
    name = "arca_access_tickets",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_arca_access_tickets_tenant_service",
        columnNames = {"tenant_id", "service"}
    )
)
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ArcaAccessTicket {

    /** Margen de seguridad: se considera vencido este tiempo antes de la expiración real. */
    private static final long EXPIRY_MARGIN_MINUTES = 10;

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(updatable = false, nullable = false)
    private UUID id;

    /** Identificador del tenant dueño del ticket, opaco para la librería. */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** Servicio de ARCA para el que se emitió el TA (p. ej. {@code wsfe}). */
    @Column(nullable = false, length = 32)
    private String service;

    /** Token del TA, cifrado con AES-256-GCM. */
    @Convert(converter = AesGcmAttributeConverter.class)
    @Column(nullable = false, columnDefinition = "text")
    private String token;

    /** Firma del TA, cifrada con AES-256-GCM. */
    @Convert(converter = AesGcmAttributeConverter.class)
    @Column(nullable = false, columnDefinition = "text")
    private String sign;

    /** Momento de generación informado por ARCA (instante UTC). */
    @Column(name = "generation_time")
    private Instant generationTime;

    /** Momento de expiración informado por ARCA (instante UTC). */
    @Column(name = "expiration_time", nullable = false)
    private Instant expirationTime;

    // -------------------------------------------------------------------------
    // Métodos de dominio
    // -------------------------------------------------------------------------

    /** Reemplaza el token/sign y las fechas tras renovar el TA contra el WSAA. */
    public void renovar(String token, String sign,
                        Instant generationTime, Instant expirationTime) {
        this.token = token;
        this.sign = sign;
        this.generationTime = generationTime;
        this.expirationTime = expirationTime;
    }

    /**
     * @return {@code true} si el TA ya venció (o vence dentro del margen de seguridad)
     *         y por lo tanto hay que renovarlo. Compara en instantes (UTC), sin depender de la
     *         zona horaria del sistema.
     */
    public boolean isExpired() {
        return Instant.now().isAfter(expirationTime.minus(EXPIRY_MARGIN_MINUTES, ChronoUnit.MINUTES));
    }
}
