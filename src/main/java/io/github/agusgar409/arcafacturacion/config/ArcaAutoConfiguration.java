package io.github.agusgar409.arcafacturacion.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Auto-configuración de la librería: registra las entidades/repositorios JPA, los beans de
 * infraestructura (cliente HTTP, servicios, convertidor de cifrado) y habilita el scheduling
 * necesario para el scheduler de emisión embebido.
 *
 * <p>Se descubre automáticamente vía
 * {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports} — el
 * host no necesita anotar nada, solo agregar la dependencia y configurar las propiedades
 * {@code arca.*} (ver el README).</p>
 */
@AutoConfiguration
@EnableConfigurationProperties({ArcaProperties.class, ArcaCryptoProperties.class})
@Import(ArcaHttpClientConfig.class)
@EntityScan("io.github.agusgar409.arcafacturacion.model")
@EnableJpaRepositories("io.github.agusgar409.arcafacturacion.repository")
@ComponentScan({
        "io.github.agusgar409.arcafacturacion.soap",
        "io.github.agusgar409.arcafacturacion.qr",
        "io.github.agusgar409.arcafacturacion.crypto",
        "io.github.agusgar409.arcafacturacion.service"
})
@EnableScheduling
public class ArcaAutoConfiguration {
}
