CREATE TABLE assistant_conversation (
    id VARCHAR(36) PRIMARY KEY,
    owner_id VARCHAR(36) NOT NULL,
    owner_role VARCHAR(20) NOT NULL,
    title VARCHAR(120) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (owner_id) REFERENCES farm_user(id),
    INDEX assistant_owner_updated (owner_id, updated_at, id)
);

CREATE TABLE assistant_message (
    conversation_id VARCHAR(36) NOT NULL,
    turn_id VARCHAR(36) NOT NULL,
    turn_number INTEGER NOT NULL,
    speaker VARCHAR(10) NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(12) NOT NULL,
    sources_json TEXT NOT NULL,
    PRIMARY KEY (conversation_id, turn_id, speaker),
    UNIQUE (conversation_id, turn_number, speaker),
    FOREIGN KEY (conversation_id) REFERENCES assistant_conversation(id) ON DELETE CASCADE
);
