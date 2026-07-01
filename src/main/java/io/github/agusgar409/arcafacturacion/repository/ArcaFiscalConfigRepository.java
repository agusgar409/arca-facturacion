package io.github.agusgar409.arcafacturacion.repository;

import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio para {@link ArcaFiscalConfig}.
 *
 * <p>Provee el acceso a la configuración fiscal de un tenant, usada al emitir
 * comprobantes y al autenticarse contra el WSAA de ARCA.</p>
 */
public interface ArcaFiscalConfigRepository extends JpaRepository<ArcaFiscalConfig, UUID> {

    /** Busca la configuración fiscal del tenant dado. */
    Optional<ArcaFiscalConfig> findByTenantId(UUID tenantId);

    /** Devuelve {@code true} si el tenant ya tiene configuración fiscal. */
    boolean existsByTenantId(UUID tenantId);
}
