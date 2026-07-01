package io.github.agusgar409.arcafacturacion.repository;

import io.github.agusgar409.arcafacturacion.model.ArcaAccessTicket;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio para {@link ArcaAccessTicket} (cache del Ticket de Acceso de WSAA).
 */
public interface ArcaAccessTicketRepository extends JpaRepository<ArcaAccessTicket, UUID> {

    /** Busca el TA cacheado de un tenant para un servicio dado (p. ej. {@code wsfe}). */
    Optional<ArcaAccessTicket> findByTenantIdAndService(UUID tenantId, String service);
}
