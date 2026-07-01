package io.github.agusgar409.arcafacturacion.soap;

import io.github.agusgar409.arcafacturacion.config.ArcaProperties;
import io.github.agusgar409.arcafacturacion.exception.ArcaBusinessException;
import io.github.agusgar409.arcafacturacion.model.ArcaAccessTicket;
import io.github.agusgar409.arcafacturacion.model.ArcaFiscalConfig;
import io.github.agusgar409.arcafacturacion.model.ArcaLoginCooldown;
import io.github.agusgar409.arcafacturacion.repository.ArcaAccessTicketRepository;
import io.github.agusgar409.arcafacturacion.repository.ArcaLoginCooldownRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Autenticación contra el WSAA de ARCA con cache del Ticket de Acceso (TA).
 *
 * <p>El TA vale 12 horas y ARCA rechaza pedir uno nuevo mientras el anterior sigue vigente,
 * así que se cachea por tenant y servicio (tabla {@code arca_access_tickets}). Solo se
 * solicita uno nuevo cuando el cacheado venció (con margen de seguridad).</p>
 */
@Service
public class ArcaWsaaService {

    private static final Logger log = LoggerFactory.getLogger(ArcaWsaaService.class);

    /**
     * Pausa entre intentos de login al WSAA tras un fallo. Si ARCA tiene un TA vigente que perdimos
     * ({@code alreadyAuthenticated}), pedir uno nuevo falla durante hasta 12 h: sin esta pausa el
     * scheduler (cada 60 s por default) golpearía a ARCA cientos de veces. Se persiste por (tenant,
     * servicio) en {@code arca_login_cooldowns} para sobrevivir redeploys y funcionar con varias
     * instancias.
     */
    private static final Duration LOGIN_COOLDOWN = Duration.ofMinutes(5);

    private final ArcaAccessTicketRepository ticketRepository;
    private final ArcaLoginCooldownRepository cooldownRepository;
    private final TraSigner traSigner;
    private final ArcaWsaaClient wsaaClient;
    private final ArcaProperties properties;

    /** Auto-referencia (proxy) para invocar métodos transaccionales desde dentro de la clase. */
    private ArcaWsaaService self;

    public ArcaWsaaService(ArcaAccessTicketRepository ticketRepository,
                           ArcaLoginCooldownRepository cooldownRepository,
                           TraSigner traSigner,
                           ArcaWsaaClient wsaaClient,
                           ArcaProperties properties) {
        this.ticketRepository = ticketRepository;
        this.cooldownRepository = cooldownRepository;
        this.traSigner = traSigner;
        this.wsaaClient = wsaaClient;
        this.properties = properties;
    }

    @Autowired
    public void setSelf(@Lazy ArcaWsaaService self) {
        this.self = self;
    }

    /** Devuelve el proxy auto-inyectado, o {@code this} en tests sin contexto Spring. */
    private ArcaWsaaService self() {
        return self != null ? self : this;
    }

    /**
     * Devuelve credenciales válidas para el servicio dado, reusando el TA cacheado si sigue
     * vigente o renovándolo contra el WSAA en caso contrario.
     *
     * @param config  configuración fiscal del tenant (CUIT, cert, clave, entorno)
     * @param service servicio de ARCA (p. ej. {@code wsfe})
     * @return token y sign del TA vigente
     */
    // REQUIRES_NEW a propósito: el TA se persiste en su propia transacción, desacoplado de la
    // emisión que lo invoca (ArcaInvoiceService.emitir). Así un TA recién obtenido de ARCA queda
    // cacheado de forma durable aunque la emisión falle y revierta después; de lo contrario el TA
    // se perdería en el rollback y la siguiente corrida pediría otro, recibiendo de ARCA el fault
    // "coe.alreadyAuthenticated" (el anterior sigue vigente 12 h). Además aísla los fallos del WSAA:
    // solo revierten esta sub-transacción, no la de la emisión, que así puede marcar el comprobante
    // FALLIDO y commitear (incrementando el contador de intentos).
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ArcaCredentials getCredentials(ArcaFiscalConfig config, String service) {
        UUID tenantId = config.getTenantId();
        ArcaAccessTicket ticket = ticketRepository
                .findByTenantIdAndService(tenantId, service)
                .orElse(null);

        if (ticket != null && !ticket.isExpired()) {
            return new ArcaCredentials(ticket.getToken(), ticket.getSign());
        }

        // Sin TA cacheado vigente: respetamos la pausa persistida si el último login falló hace poco,
        // para no golpear a ARCA en cada corrida mientras dure el bloqueo (alreadyAuthenticated u otra
        // caída). La pausa vive en BD, así que sobrevive redeploys y vale para todas las instancias.
        cooldownRepository.findByTenantIdAndService(tenantId, service)
                .filter(ArcaLoginCooldown::isActive)
                .ifPresent(c -> {
                    throw new ArcaTransientException(
                            "Login a ARCA en pausa tras un fallo reciente; se reintenta después de "
                                    + c.getBlockedUntil());
                });

        try {
            ArcaCredentials creds = renovar(config, service, ticket);
            limpiarCooldown(tenantId, service);
            return creds;
        } catch (ArcaTransientException e) {
            // El cooldown se persiste en su propia transacción (REQUIRES_NEW) para que sobreviva al
            // rollback de esta sub-transacción al propagarse el fallo.
            self().registrarCooldown(tenantId, service);
            throw e;
        }
    }

    /** Borra la pausa de login (si existe) tras un login exitoso. */
    private void limpiarCooldown(UUID tenantId, String service) {
        cooldownRepository.findByTenantIdAndService(tenantId, service)
                .ifPresent(cooldownRepository::delete);
    }

    /**
     * Persiste/renueva la pausa de login en una transacción propia, de modo que el bloqueo quede
     * registrado de forma durable aunque la transacción de {@link #getCredentials} revierta al fallar.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarCooldown(UUID tenantId, String service) {
        Instant until = Instant.now().plus(LOGIN_COOLDOWN);
        ArcaLoginCooldown cooldown = cooldownRepository
                .findByTenantIdAndService(tenantId, service)
                .orElse(null);
        if (cooldown != null) {
            cooldown.renovar(until);
            cooldownRepository.save(cooldown);
        } else {
            cooldownRepository.save(ArcaLoginCooldown.builder()
                    .tenantId(tenantId)
                    .service(service)
                    .blockedUntil(until)
                    .build());
        }
    }

    private ArcaCredentials renovar(ArcaFiscalConfig config, String service, ArcaAccessTicket existing) {
        String wsaaUrl = properties.endpointsFor(config.getEnvironment()).getWsaaUrl();
        if (wsaaUrl == null || wsaaUrl.isBlank()) {
            throw new ArcaBusinessException("No está configurada la URL del WSAA de ARCA para el entorno "
                    + config.getEnvironment());
        }

        String tra = traSigner.buildTra(service);
        String cms = traSigner.signTra(tra, config.getCertificatePem(), config.getPrivateKeyPem());
        String responseXml = wsaaClient.loginCms(wsaaUrl, cms);

        Document doc = SoapXml.parse(responseXml);
        String token = SoapXml.requireText(doc, "token");
        String sign = SoapXml.requireText(doc, "sign");
        Instant generationTime = parseDateTime(SoapXml.firstText(doc, "generationTime"));
        Instant expirationTime = parseDateTime(SoapXml.requireText(doc, "expirationTime"));

        if (existing != null) {
            existing.renovar(token, sign, generationTime, expirationTime);
            ticketRepository.save(existing);
        } else {
            ArcaAccessTicket nuevo = ArcaAccessTicket.builder()
                    .tenantId(config.getTenantId())
                    .service(service)
                    .token(token)
                    .sign(sign)
                    .generationTime(generationTime)
                    .expirationTime(expirationTime)
                    .build();
            ticketRepository.save(nuevo);
        }

        log.info("TA de ARCA renovado para tenant {} servicio {} (vence {})",
                config.getTenantId(), service, expirationTime);
        return new ArcaCredentials(token, sign);
    }

    /**
     * Convierte una fecha ISO-8601 con offset (formato de ARCA) a {@link Instant} (UTC), para que las
     * comparaciones de expiración no dependan de la zona horaria del sistema.
     */
    private Instant parseDateTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return OffsetDateTime.parse(value.trim()).toInstant();
    }
}
