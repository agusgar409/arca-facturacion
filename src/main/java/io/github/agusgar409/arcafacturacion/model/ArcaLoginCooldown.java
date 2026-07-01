package io.github.agusgar409.arcafacturacion.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * Pausa persistida entre intentos de login al WSAA de ARCA tras un fallo.
 *
 * <p>Si ARCA tiene un TA vigente que perdimos ({@code alreadyAuthenticated}), pedir uno nuevo falla
 * durante hasta 12 h. Sin esta pausa el scheduler de emisión golpearía a ARCA cientos de veces.
 * Se persiste por (tenant, servicio) — en vez de en memoria — para sobrevivir a los redeploys
 * y funcionar con varias instancias.</p>
 */
@Entity
@Table(
    name = "arca_login_cooldowns",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_arca_login_cooldowns_tenant_service",
        columnNames = {"tenant_id", "service"}
    )
)
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ArcaLoginCooldown {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(updatable = false, nullable = false)
    private UUID id;

    /** Identificador del tenant al que aplica la pausa, opaco para la librería. */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** Servicio de ARCA en pausa (p. ej. {@code wsfe}). */
    @Column(nullable = false, length = 32)
    private String service;

    /** Instante hasta el cual no se debe reintentar el login. */
    @Column(name = "blocked_until", nullable = false)
    private Instant blockedUntil;

    /** Adelanta/atrasa la pausa a un nuevo instante. */
    public void renovar(Instant blockedUntil) {
        this.blockedUntil = blockedUntil;
    }

    /** @return {@code true} si la pausa sigue vigente en este instante. */
    public boolean isActive() {
        return Instant.now().isBefore(blockedUntil);
    }
}
