package io.github.agusgar409.arcafacturacion.service.dto;

import io.github.agusgar409.arcafacturacion.model.ArcaInvoice;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceDocumentType;
import io.github.agusgar409.arcafacturacion.model.enums.ArcaInvoiceStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Representa un comprobante (factura o nota de crédito) para exponer al host.
 *
 * @param id            id del comprobante
 * @param documentType  factura o nota de crédito
 * @param status        estado de emisión ante ARCA
 * @param cbteTipo      tipo de comprobante (código ARCA)
 * @param puntoVenta    punto de venta
 * @param cbteNumero    número de comprobante (si fue autorizado)
 * @param cae           CAE otorgado (si fue autorizado)
 * @param caeVencimiento vencimiento del CAE
 * @param qrUrl         URL del QR (si fue autorizado)
 * @param importeNeto   neto gravado
 * @param importeIva    IVA
 * @param importeTotal  total
 * @param errorMessage  detalle del último error (si está FAILED)
 * @param createdAt     creación
 * @param authorizedAt  autorización (si fue autorizado)
 */
public record ArcaInvoiceResponse(
        UUID id,
        ArcaInvoiceDocumentType documentType,
        ArcaInvoiceStatus status,
        Integer cbteTipo,
        Integer puntoVenta,
        Long cbteNumero,
        String cae,
        LocalDate caeVencimiento,
        String qrUrl,
        BigDecimal importeNeto,
        BigDecimal importeIva,
        BigDecimal importeTotal,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime authorizedAt
) {
    /** Zona en la que se exponen los timestamps (almacenados como {@code Instant} en UTC). */
    private static final ZoneId ZONA_ARGENTINA = ZoneId.of("America/Argentina/Buenos_Aires");

    public static ArcaInvoiceResponse of(ArcaInvoice i) {
        return new ArcaInvoiceResponse(
                i.getId(),
                i.getDocumentType(),
                i.getStatus(),
                i.getCbteTipo(),
                i.getPuntoVenta(),
                i.getCbteNumero(),
                i.getCae(),
                i.getCaeVencimiento(),
                i.getQrUrl(),
                i.getImporteNeto(),
                i.getImporteIva(),
                i.getImporteTotal(),
                i.getErrorMessage(),
                enZonaArgentina(i.getCreatedAt()),
                enZonaArgentina(i.getAuthorizedAt()));
    }

    private static LocalDateTime enZonaArgentina(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZONA_ARGENTINA);
    }
}
