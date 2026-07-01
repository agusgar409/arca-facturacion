-- Referencia de esquema para arca-facturacion-spring-boot-starter.
-- NO auto-ejecutable: esta ruta no es escaneada por Flyway/Liquibase. Copiá este contenido a tu
-- propia migracion versionada (p. ej. V{n}__arca_fiscal_configs.sql) del host.
--
-- Configuracion fiscal de ARCA de un tenant (CUIT, punto de venta, certificado/clave cifrados).
-- tenant_id es un identificador opaco para la libreria: el host decide que representa (su propio
-- restaurante/comercio/cuenta) y no hay FK hacia ninguna tabla del host.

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
