package io.github.agusgar409.arcafacturacion.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Provee el {@link HttpClient} compartido para las llamadas SOAP a los web services de ARCA
 * (WSAA y WSFEv1). Se expone como bean para poder configurar timeouts desde {@code arca.http}
 * y para reusar el pool de conexiones que mantiene internamente el cliente del JDK.
 */
@Configuration
public class ArcaHttpClientConfig {

    @Bean
    public HttpClient arcaHttpClient(ArcaProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(properties.getHttp().getConnectTimeoutSeconds()))
                .build();
    }
}
