package io.github.agusgar409.arcafacturacion.repository;

import io.github.agusgar409.arcafacturacion.model.ArcaLoginCooldown;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio para {@link ArcaLoginCooldown} (pausa persistida de login al WSAA).
 */
public interface ArcaLoginCooldownRepository extends JpaRepository<ArcaLoginCooldown, UUID> {

    /** Busca la pausa de un tenant para un servicio dado (p. ej. {@code wsfe}). */
    Optional<ArcaLoginCooldown> findByTenantIdAndService(UUID tenantId, String service);
}
