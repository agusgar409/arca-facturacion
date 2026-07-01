package io.github.agusgar409.arcafacturacion.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Scheduler embebido que emite los comprobantes pendientes ante ARCA, desacoplando la emisión del
 * flujo del host (que solo crea el comprobante en {@code PENDING} vía
 * {@link ArcaInvoiceService#crearComprobantePendiente}).
 *
 * <p>Se registra automáticamente salvo que el host desactive {@code arca.emission.scheduler-enabled}
 * (ver {@code ArcaAutoConfiguration}), en cuyo caso el host debe invocar
 * {@link ArcaInvoiceService#procesarPendientes()} con su propia estrategia de scheduling.</p>
 *
 * <p><strong>Invariante de numeración:</strong> se usa {@code fixedDelay} (no {@code fixedRate}) a
 * propósito: garantiza que una corrida no arranque hasta que termine la anterior, así la numeración
 * "último autorizado + 1" no se solapa. No cambiar a {@code fixedRate}. Si en el futuro el host corre
 * varias instancias de esta librería, hace falta un lock distribuido (p. ej. ShedLock); como defensa
 * adicional la tabla {@code arca_invoices} tiene un índice único sobre
 * {@code (tenant_id, cbte_tipo, punto_venta, cbte_numero)}. Ver el caveat de multi-instancia en el
 * README.</p>
 */
@Service
@ConditionalOnProperty(prefix = "arca.emission", name = "scheduler-enabled", matchIfMissing = true)
public class ArcaInvoiceEmissionScheduler {

    private static final Logger log = LoggerFactory.getLogger(ArcaInvoiceEmissionScheduler.class);

    private final ArcaInvoiceService invoiceService;

    public ArcaInvoiceEmissionScheduler(ArcaInvoiceService invoiceService) {
        this.invoiceService = invoiceService;
    }

    /**
     * Busca los comprobantes a emitir y los procesa. Corre periódicamente
     * (ver {@code arca.emission-interval-ms}).
     *
     * @return la cantidad de comprobantes procesados en esta corrida (útil para los tests).
     */
    @Scheduled(fixedDelayString = "${arca.emission-interval-ms:60000}")
    public int procesarPendientes() {
        int procesados = invoiceService.procesarPendientes();
        if (procesados > 0) {
            log.info("Scheduler de emisión ARCA procesó {} comprobante(s)", procesados);
        }
        return procesados;
    }
}
