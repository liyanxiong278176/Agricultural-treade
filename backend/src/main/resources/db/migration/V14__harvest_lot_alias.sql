CREATE TABLE harvest_lot_alias (
    legacy_id VARCHAR(160) PRIMARY KEY,
    lot_id VARCHAR(160) NOT NULL,
    INDEX harvest_lot_alias_current(lot_id)
);
