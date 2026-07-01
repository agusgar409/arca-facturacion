-- Referencia de esquema para arca-facturacion-spring-boot-starter. NO auto-ejecutable (ver
-- 001_arca_fiscal_configs.sql para el detalle). Copiá este contenido a tu propia migracion.
--
-- Cache del Ticket de Acceso (TA) del WSAA, por tenant y servicio (p. ej. "wsfe"). token/sign
-- llegan cifrados desde la aplicacion (AesGcmAttributeConverter): esta tabla nunca ve el valor
-- en claro.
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

-- Pausa persistida entre intentos de login al WSAA tras un fallo (evita golpear a ARCA en cada
-- corrida del scheduler mientras dure el bloqueo).
CREATE TABLE arca_login_cooldowns (
    id             UUID        NOT NULL PRIMARY KEY,
    tenant_id      UUID        NOT NULL,
    service        VARCHAR(32) NOT NULL,
    blocked_until  TIMESTAMP   NOT NULL,
    CONSTRAINT uk_arca_login_cooldowns_tenant_service UNIQUE (tenant_id, service)
);
