ALTER TABLE assistant_conversation ADD COLUMN active_turn VARCHAR(36);
ALTER TABLE assistant_message MODIFY COLUMN content LONGTEXT NOT NULL;
ALTER TABLE assistant_message ADD COLUMN parent_turn VARCHAR(36) NOT NULL DEFAULT '__legacy__';
ALTER TABLE assistant_message ADD COLUMN thinking LONGTEXT;
ALTER TABLE assistant_message ADD COLUMN web_sources TEXT;
ALTER TABLE assistant_message ADD COLUMN options_json TEXT;

CREATE TABLE assistant_attachment (
    id VARCHAR(36) PRIMARY KEY,
    conversation_id VARCHAR(36) NOT NULL,
    turn_id VARCHAR(36),
    name VARCHAR(255) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    byte_size BIGINT NOT NULL,
    original LONGBLOB NOT NULL,
    provider_id VARCHAR(120),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (conversation_id) REFERENCES assistant_conversation(id) ON DELETE CASCADE,
    INDEX assistant_attachment_turn (conversation_id, turn_id)
);

CREATE TABLE assistant_file_cleanup (
    provider_id VARCHAR(120) PRIMARY KEY,
    attempts INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);

CREATE TABLE assistant_attachment_chunk (
    attachment_id VARCHAR(36) NOT NULL,
    chunk_number INTEGER NOT NULL,
    data MEDIUMBLOB NOT NULL,
    PRIMARY KEY (attachment_id,chunk_number),
    FOREIGN KEY (attachment_id) REFERENCES assistant_attachment(id) ON DELETE CASCADE
);
