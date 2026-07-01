package io.github.agusgar409.arcafacturacion.repository;

import io.github.agusgar409.arcafacturacion.model.ArcaInvoice;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceDocumentType;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio para {@link ArcaInvoice}.
 *
 * <p>Provee la consulta por estado que usa el scheduler de emisión para tomar los
 * comprobantes pendientes/fallidos, y el lookup por {@code externalReference} para garantizar la
 * idempotencia (un comprobante por hecho de negocio del host).</p>
 */
public interface ArcaInvoiceRepository extends JpaRepository<ArcaInvoice, UUID> {

    /** Comprobantes de un hecho de negocio (factura + notas de crédito), del más viejo al más nuevo. */
    List<ArcaInvoice> findByExternalReferenceOrderByCreatedAtAsc(UUID externalReference);

    /** Devuelve {@code true} si ya existe un comprobante de ese tipo para la referencia (idempotencia). */
    boolean existsByExternalReferenceAndDocumentType(UUID externalReference, ArcaInvoiceDocumentType documentType);

    /** Notas de crédito ya emitidas (o en curso) sobre una factura. */
    List<ArcaInvoice> findByComprobanteAsociadoId(UUID comprobanteAsociadoId);

    /**
     * Comprobantes pendientes o fallidos con menos de {@code maxIntentos} intentos,
     * candidatos a (re)emisión.
     */
    List<ArcaInvoice> findByStatusInAndIntentosLessThan(List<ArcaInvoiceStatus> statuses, int maxIntentos);

    /** Busca un comprobante scopeado al tenant dueño (para la API de consulta). */
    Optional<ArcaInvoice> findByIdAndTenantId(UUID id, UUID tenantId);
}
