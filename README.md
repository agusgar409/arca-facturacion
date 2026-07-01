# arca-facturacion-spring-boot-starter

Facturación electrónica ARCA/AFIP (Argentina) **in-process** para aplicaciones Spring Boot:
autenticación WSAA, emisión de comprobantes con CAE vía WSFEv1, y el QR obligatorio (RG 4892).

**Las claves fiscales de tus tenants nunca salen de tu propio backend.** A diferencia de
intermediarios en la nube (p. ej. AfipSDK), que firman el TRA en sus servidores y por lo tanto
exigen enviarles la clave privada de cada contribuyente, esta librería corre embebida en tu propia
aplicación: el certificado y la clave privada se cifran en reposo con AES-256-GCM y nunca viajan a
un tercero. Esta librería nace de extraer la facturación electrónica de
[Mesaza](https://github.com/agusgar409/Mesaza) para poder reusarla en otros proyectos.

## Estado y disclaimer

Extraída de una app en producción y probada contra el ambiente de **homologación** de ARCA. No es
asesoría legal ni contable — validá tu caso puntual (condición de IVA, tipo de comprobante,
obligaciones de entrega) con tu contador antes de ir a producción. Sin garantía; usar bajo tu
propio criterio.

## Requisitos

- Java 21
- Spring Boot 3.5.x (usa Spring Data JPA, `@ConfigurationProperties`, `@Scheduled`)
- PostgreSQL o H2 (cualquier base soportada por Hibernate)
- Tu propia herramienta de migraciones (Flyway, Liquibase, lo que uses) — ver "Esquema de base de
  datos requerido" abajo

## Instalación

Vía [JitPack](https://jitpack.io/):

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.agusgar409</groupId>
    <artifactId>arca-facturacion</artifactId>
    <version>v0.1.0</version>
</dependency>
```

(Ajustá el tag/version al release que quieras consumir. Si preferís no depender de JitPack, cloná
el repo y hacé `mvn install` para publicarlo en tu `~/.m2` local con las coordenadas del `pom.xml`:
`io.github.agusgar409:arca-facturacion-spring-boot-starter`.)

La auto-configuración se activa sola (vía
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`) apenas la
dependencia está en el classpath — no hace falta ningún `@Import` ni `@ComponentScan` manual en tu
app.

## Esquema de base de datos requerido

**La librería no ejecuta migraciones automáticamente.** El SQL de referencia vive en
`src/main/resources/db/reference/*.sql` dentro del jar — una ruta que Flyway/Liquibase nunca
escanean por defecto — justamente para que **no** lo corran solos ni colisionen con tu propio
versionado de migraciones. Copiá ese contenido a tu propia migración (p. ej.
`V{n}__arca_facturacion.sql` si usás Flyway).

Las tablas están prefijadas con `arca_` para no chocar con nombres que ya tengas. Ninguna tiene FK
hacia tablas tuyas: `tenant_id` y `external_reference` son identificadores opacos que vos decidís
qué representan (tu propio restaurante/comercio/cuenta, y el pago/orden que factura,
respectivamente).

```sql
CREATE TABLE arca_fiscal_configs (
    id               UUID          NOT NULL PRIMARY KEY,
    tenant_id        UUID          NOT NULL,
    cuit             VARCHAR(13)   NOT NULL,
    condicion_iva    VARCHAR(30)   NOT NULL,
    punto_venta      INTEGER       NOT NULL,
    certificate_pem  TEXT          NOT NULL,
    private_key_pem  TEXT          NOT NULL,
    environment      VARCHAR(20)   NOT NULL DEFAULT 'HOMOLOGACION',
    created_at       TIMESTAMP     NOT NULL,
    updated_at       TIMESTAMP,
    CONSTRAINT uk_arca_fiscal_configs_tenant UNIQUE (tenant_id)
);

CREATE TABLE arca_access_tickets (
    id               UUID         NOT NULL PRIMARY KEY,
    tenant_id        UUID         NOT NULL,
    service          VARCHAR(32)  NOT NULL,
    token            TEXT         NOT NULL,
    sign             TEXT         NOT NULL,
    generation_time  TIMESTAMP,
    expiration_time  TIMESTAMP    NOT NULL,
    CONSTRAINT uk_arca_access_tickets_tenant_service UNIQUE (tenant_id, service)
);

CREATE TABLE arca_login_cooldowns (
    id             UUID        NOT NULL PRIMARY KEY,
    tenant_id      UUID        NOT NULL,
    service        VARCHAR(32) NOT NULL,
    blocked_until  TIMESTAMP   NOT NULL,
    CONSTRAINT uk_arca_login_cooldowns_tenant_service UNIQUE (tenant_id, service)
);

CREATE TABLE arca_invoices (
    id                       UUID           NOT NULL PRIMARY KEY,
    external_reference       UUID           NOT NULL,
    tenant_id                UUID           NOT NULL,
    document_type            VARCHAR(20)    NOT NULL DEFAULT 'FACTURA',
    comprobante_asociado_id  UUID,
    cbte_tipo                INTEGER,
    punto_venta              INTEGER,
    cbte_numero              BIGINT,
    cbte_fecha               DATE,
    doc_tipo                 INTEGER,
    doc_nro                  BIGINT,
    importe_neto             NUMERIC(12,2) NOT NULL DEFAULT 0,
    importe_iva              NUMERIC(12,2) NOT NULL DEFAULT 0,
    importe_total            NUMERIC(12,2) NOT NULL DEFAULT 0,
    cae                      VARCHAR(20),
    cae_vencimiento          DATE,
    qr_url                   TEXT,
    status                   VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    error_message            TEXT,
    intentos                 INTEGER        NOT NULL DEFAULT 0,
    created_at               TIMESTAMP      NOT NULL,
    authorized_at            TIMESTAMP,
    CONSTRAINT fk_arca_invoices_comprobante_asociado
        FOREIGN KEY (comprobante_asociado_id) REFERENCES arca_invoices (id)
);
CREATE INDEX idx_arca_invoices_status ON arca_invoices (status);
CREATE INDEX idx_arca_invoices_external_reference ON arca_invoices (external_reference);
CREATE INDEX idx_arca_invoices_comprobante_asociado ON arca_invoices (comprobante_asociado_id);
CREATE UNIQUE INDEX uk_arca_invoices_numeracion
    ON arca_invoices (tenant_id, cbte_tipo, punto_venta, cbte_numero);
```

## Configuración

Todas las propiedades van bajo el prefijo `arca.*`:

| Propiedad | Default | Descripción |
|---|---|---|
| `arca.homologacion.wsaa-url` | — | URL del WSAA en homologación |
| `arca.homologacion.wsfe-url` | — | URL del WSFEv1 en homologación |
| `arca.produccion.wsaa-url` | — | URL del WSAA en producción |
| `arca.produccion.wsfe-url` | — | URL del WSFEv1 en producción |
| `arca.emission-interval-ms` | `60000` | Cada cuánto corre el scheduler de emisión embebido |
| `arca.max-emission-attempts` | `5` | Tope de reintentos antes de dejar un comprobante `FAILED` definitivo |
| `arca.qr-base-url` | `https://www.afip.gob.ar/fe/qr/?p=` | Base de la URL pública del QR (RG 4892) |
| `arca.http.connect-timeout-seconds` | `15` | Timeout de conexión del cliente HTTP hacia ARCA |
| `arca.emission.scheduler-enabled` | `true` | Si `false`, la librería no registra su propio `@Scheduled` (ver el caveat de abajo) |
| `arca.crypto.encryption-key-base64` | — | Clave AES-256 (32 bytes en Base64) para cifrar cert/clave/TA en reposo |
| `arca.crypto.allow-insecure-dev-key` | `false` | Si `true`, permite arrancar sin clave real (clave de desarrollo fija, solo un warning) |

Ejemplo (`application.yml`):

```yaml
arca:
  homologacion:
    wsaa-url: https://wsaahomo.afip.gov.ar/ws/services/LoginCms
    wsfe-url: https://wswhomo.afip.gov.ar/wsfev1/service.asmx
  produccion:
    wsaa-url: https://wsaa.afip.gov.ar/ws/services/LoginCms
    wsfe-url: https://servicios1.afip.gov.ar/wsfev1/service.asmx
  crypto:
    encryption-key-base64: ${MI_CLAVE_DE_CIFRADO}   # openssl rand -base64 32
```

`MI_CLAVE_DE_CIFRADO` es solo un ejemplo — la librería no impone ningún nombre de variable de
entorno, bindeá `arca.crypto.encryption-key-base64` desde la que prefieras.

**Al arrancar sin una clave real** (`arca.crypto.encryption-key-base64` vacía) **y sin
`arca.crypto.allow-insecure-dev-key=true`, el arranque falla explícitamente** (`IllegalStateException`).
Esto es intencional: esa clave cifra material fiscal sensible de todos tus tenants, y arrancar en
un entorno real sin ella significaría cifrar todo con un valor públicamente conocido. Activá el
flag `allow-insecure-dev-key` solo en tus propios perfiles de test/desarrollo.

## Guía de integración rápida

1. Agregá la dependencia y las propiedades `arca.*` (arriba).
2. Copiá el SQL de referencia a tu propia migración y correla.
3. Cargá la configuración fiscal de un tenant:

   ```java
   @Autowired ArcaFiscalConfigService fiscalConfigService;

   fiscalConfigService.upsertConfig(tenantId, new ArcaFiscalConfigRequest(
       "20111111112", CondicionIva.RESPONSABLE_INSCRIPTO, /* puntoVenta */ 1,
       certificatePem, privateKeyPem, ArcaEnvironment.HOMOLOGACION));
   ```

4. Cuando confirmes el hecho de negocio que factura (p. ej. dentro de tu propio webhook de pago),
   creá la factura `PENDING` — no llama a ARCA, es instantáneo:

   ```java
   @Autowired ArcaInvoiceService invoiceService;

   invoiceService.crearComprobantePendiente(
       new CrearComprobanteRequest(tenantId, externalReference, importeTotal));
   ```

   Igual que en el diseño original de Mesaza: envolvé esta llamada en un `try/catch` amplio si la
   hacés dentro de la transacción de tu webhook, para que un fallo de facturación nunca tumbe la
   confirmación del pago.

5. El scheduler embebido (o tu propio scheduling si lo desactivaste, ver abajo) emite el
   comprobante contra ARCA en segundo plano.
6. Consultá el resultado:

   ```java
   List<ArcaInvoiceResponse> comprobantes =
       invoiceService.getComprobantesByExternalReference(tenantId, externalReference);

   byte[] qrPng = invoiceService.getQrPng(tenantId, invoiceId);
   ```

## Referencia de API pública

- `ArcaInvoiceService`
  - `crearComprobantePendiente(CrearComprobanteRequest)` — crea la factura `PENDING`, idempotente.
  - `crearNotaCredito(tenantId, externalReference, monto)` — nota de crédito sobre la factura
    autorizada; `monto = null` acredita el saldo restante.
  - `emitir(invoiceId)` / `procesarPendientes()` — emiten uno o todos los comprobantes
    pendientes/fallidos ante ARCA. `procesarPendientes()` es el método que usa el scheduler
    embebido; también podés llamarlo vos mismo si lo desactivaste.
  - `getComprobantesByExternalReference(tenantId, externalReference)` — lista factura + notas de
    crédito, scopeado al tenant.
  - `getQrPng(tenantId, invoiceId)` — PNG del QR de un comprobante autorizado.
  - `consultarEnArca(tenantId, invoiceId)` — consulta en vivo (`FECompConsultar`) contra ARCA.
- `ArcaFiscalConfigService`
  - `getConfig(tenantId)` / `upsertConfig(tenantId, ArcaFiscalConfigRequest)` — CRUD 1:1 de la
    configuración fiscal; nunca expone certificado/clave en las respuestas.

## Scheduling y multi-instancia — leer antes de escalar horizontalmente

El scheduler embebido (`ArcaInvoiceEmissionScheduler`) usa `fixedDelay` (nunca `fixedRate`) **a
propósito**: garantiza que una corrida no arranque hasta que termine la anterior, lo que sostiene
el invariante de numeración "último autorizado + 1" sin solapamientos. **Si corrés más de una
instancia de tu aplicación con el scheduler embebido activo, ese invariante se rompe** — dos
instancias podrían numerar el mismo comprobante en paralelo.

Opciones:
- Correr una sola instancia con el scheduler activo (default), o
- Poner `arca.emission.scheduler-enabled=false` y llamar vos mismo a
  `ArcaInvoiceService.procesarPendientes()` envuelto en tu propia estrategia de scheduling +
  lock distribuido (p. ej. [ShedLock](https://github.com/lukas-krecan/ShedLock)) — la librería no
  trae esa dependencia para no imponerla a quien no la necesita.

Como defensa adicional (no como solución al problema de raíz), la tabla `arca_invoices` tiene un
índice único sobre `(tenant_id, cbte_tipo, punto_venta, cbte_numero)`: en el peor caso, una
condición de carrera falla con una violación de constraint en vez de numerar dos comprobantes
iguales silenciosamente.

## Modelo de seguridad

- El certificado y la clave privada de cada tenant, y el Ticket de Acceso (token/sign) cacheado del
  WSAA, se cifran en reposo con **AES-256-GCM** (`Base64(IV[12] || ciphertext+tag)`, IV aleatorio
  por valor cifrado).
- La clave de cifrado nunca sale de tu backend ni se envía a esta librería ni a ningún tercero — vos
  la generás (`openssl rand -base64 32`) y la inyectás por configuración.
- Si la clave cambia, todo lo cifrado con la anterior queda ilegible: no hay rotación automática.
- El arranque falla explícitamente si falta la clave (ver "Configuración" arriba) — no hay un modo
  silencioso que exponga producción a una clave pública conocida.

## Testing

- `ArcaWsaaClient` y `ArcaWsfeGateway` son interfaces pensadas para mockear en tus tests — no hace
  falta red ni credenciales reales de ARCA para testear tu integración.
- Los tests de la librería (`./mvnw test`) corren contra H2 en memoria, sin depender de ARCA real.

## Licencia y contribución

Sin licencia formal definida todavía — abrí un issue antes de un PR grande. Extraído y mantenido
como proyecto independiente a partir de [Mesaza](https://github.com/agusgar409/Mesaza).

## Limitaciones conocidas

- El receptor por default es "consumidor final" (`DocTipo=99`, `DocNro=0`); no hay todavía una vía
  para pasar CUIT/DNI del receptor (roadmap).
- No genera ni exige ticket impreso: bajo el régimen de factura electrónica en línea (RG 4291/2018,
  sin controlador fiscal), el QR (RG 4892) + el comprobante con CAE alcanzan para cumplir la
  entrega — confirmá con tu contador si tu caso puntual difiere.
- No hay modo "SaaS multi-tenant hosteado": es una librería que corre dentro de tu propio backend,
  por diseño (ver "Modelo de seguridad").
- El scheduler embebido asume una sola instancia activa (ver "Scheduling y multi-instancia").
