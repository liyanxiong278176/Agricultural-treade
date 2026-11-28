CREATE TABLE payroll_report (
    id VARCHAR(36) PRIMARY KEY,
    month_key VARCHAR(7) NOT NULL,
    version INT NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    report_json LONGTEXT NOT NULL,
    created_by VARCHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (month_key, version)
);

CREATE TABLE payroll_report_record (
    report_id VARCHAR(36) NOT NULL,
    record_id VARCHAR(36) NOT NULL,
    PRIMARY KEY (report_id, record_id),
    INDEX payroll_report_record_lookup (record_id)
);
