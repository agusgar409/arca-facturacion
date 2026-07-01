package io.github.agusgar409.arcafacturacion.config;

import io.github.agusgar409.arcafacturacion.model.enums.ArcaEnvironment;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Propiedades de configuración de la facturación electrónica ARCA (ex-AFIP).
 *
 * <p>El entorno efectivo (homologación o producción) lo define cada tenant en su
 * configuración fiscal; por eso se configuran las URLs de ambos entornos y el servicio
 * elige el juego correcto vía {@link #endpointsFor(ArcaEnvironment)}.</p>
 */
@ConfigurationProperties(prefix = "arca")
public class ArcaProperties {

    /** Endpoints de homologación (testing). */
    private Endpoints homologacion = new Endpoints();

    /** Endpoints de producción. */
    private Endpoints produccion = new Endpoints();

    /** Cada cuánto (ms) corre el scheduler de emisión de comprobantes. */
    private long emissionIntervalMs = 60000;

    /** Máximo de intentos de emisión por comprobante antes de dejarlo FAILED definitivo. */
    private int maxEmissionAttempts = 5;

    /** URL pública base del QR de comprobantes (RG 4892); el JSON Base64 se concatena al final. */
    private String qrBaseUrl = "https://www.afip.gob.ar/fe/qr/?p=";

    /** Configuración del cliente HTTP hacia los web services de ARCA. */
    private Http http = new Http();

    /** Configuración del scheduler de emisión embebido. */
    private Emission emission = new Emission();

    /** Devuelve los endpoints (WSAA/WSFE) correspondientes al entorno dado. */
    public Endpoints endpointsFor(ArcaEnvironment environment) {
        return environment == ArcaEnvironment.PRODUCCION ? produccion : homologacion;
    }

    // -------------------------------------------------------------------------
    // Getters y setters
    // -------------------------------------------------------------------------

    public Endpoints getHomologacion() { return homologacion; }
    public void setHomologacion(Endpoints homologacion) { this.homologacion = homologacion; }

    public Endpoints getProduccion() { return produccion; }
    public void setProduccion(Endpoints produccion) { this.produccion = produccion; }

    public long getEmissionIntervalMs() { return emissionIntervalMs; }
    public void setEmissionIntervalMs(long emissionIntervalMs) { this.emissionIntervalMs = emissionIntervalMs; }

    public int getMaxEmissionAttempts() { return maxEmissionAttempts; }
    public void setMaxEmissionAttempts(int maxEmissionAttempts) { this.maxEmissionAttempts = maxEmissionAttempts; }

    public String getQrBaseUrl() { return qrBaseUrl; }
    public void setQrBaseUrl(String qrBaseUrl) { this.qrBaseUrl = qrBaseUrl; }

    public Http getHttp() { return http; }
    public void setHttp(Http http) { this.http = http; }

    public Emission getEmission() { return emission; }
    public void setEmission(Emission emission) { this.emission = emission; }

    // -------------------------------------------------------------------------
    // Clase interna: cliente HTTP
    // -------------------------------------------------------------------------

    /** Tiempos del cliente HTTP hacia ARCA. */
    public static class Http {

        /** Timeout de conexión (segundos). */
        private int connectTimeoutSeconds = 15;

        public int getConnectTimeoutSeconds() { return connectTimeoutSeconds; }
        public void setConnectTimeoutSeconds(int connectTimeoutSeconds) {
            this.connectTimeoutSeconds = connectTimeoutSeconds;
        }
    }

    // -------------------------------------------------------------------------
    // Clase interna: URLs de un entorno
    // -------------------------------------------------------------------------

    /** URLs de los web services de un entorno de ARCA. */
    public static class Endpoints {

        /** URL del WSAA (autenticación, {@code loginCms}). */
        private String wsaaUrl;

        /** URL del WSFEv1 (facturación electrónica). */
        private String wsfeUrl;

        public String getWsaaUrl() { return wsaaUrl; }
        public void setWsaaUrl(String wsaaUrl) { this.wsaaUrl = wsaaUrl; }

        public String getWsfeUrl() { return wsfeUrl; }
        public void setWsfeUrl(String wsfeUrl) { this.wsfeUrl = wsfeUrl; }
    }

    // -------------------------------------------------------------------------
    // Clase interna: scheduler embebido
    // -------------------------------------------------------------------------

    /** Configuración del scheduler de emisión embebido en la librería. */
    public static class Emission {

        /**
         * Si {@code false}, la librería no registra su propio {@code @Scheduled}; el host debe
         * llamar {@code ArcaInvoiceService.procesarPendientes()} con su propia estrategia de
         * scheduling/lock distribuido (ver advertencia de multi-instancia en el README).
         */
        private boolean schedulerEnabled = true;

        public boolean isSchedulerEnabled() { return schedulerEnabled; }
        public void setSchedulerEnabled(boolean schedulerEnabled) { this.schedulerEnabled = schedulerEnabled; }
    }
}
