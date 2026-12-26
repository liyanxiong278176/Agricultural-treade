-- Null thresholds leave reminders off, including for all pre-existing products.
ALTER TABLE product
  ADD COLUMN warn_kg DECIMAL(14,6) NULL,
  ADD COLUMN warn_pieces DECIMAL(14,6) NULL;
