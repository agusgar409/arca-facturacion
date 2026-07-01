-- Referencia de esquema para arca-facturacion-spring-boot-starter. NO auto-ejecutable (ver
-- 001_arca_fiscal_configs.sql para el detalle). Copiá este contenido a tu propia migracion.
--
-- Comprobantes (facturas y notas de credito) emitidos o por emitir ante ARCA.
-- external_reference es un identificador opaco al hecho de negocio del host (p. ej. el id de un
-- pago propio): no hay FK hacia ninguna tabla del host. comprobante_asociado_id SI es una FK,
-- pero interna a esta misma tabla (referencia la factura que una nota de credito reversa).
CREATE TABLE arca_invoices (
    id                       UUID           NOT NULL PRIMARY KEY,
    external_reference       UUID           NOT NULL,
    tenant_id                UUID           NOT NULL,
    document_type            VARCHAR(20)    NOT NULL DEFAULT 'FACTURA',
    comprobante_asociado_id  UUID,
    cbte_tipo                INTEGER,
    punto_venta              INTEGER,
    cbte_numero              BIGINT,
    cbte_fecha                DATE,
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

-- Defensa adicional del invariante de numeracion (ver el caveat de scheduling multi-instancia en
-- el README): dos comprobantes del mismo tenant no pueden compartir tipo+punto de venta+numero.
CREATE UNIQUE INDEX uk_arca_invoices_numeracion
    ON arca_invoices (tenant_id, cbte_tipo, punto_venta, cbte_numero);
