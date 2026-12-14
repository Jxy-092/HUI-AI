CREATE TABLE IF NOT EXISTS agent_user (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
    password_hash VARCHAR(160) CHARACTER SET ascii NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_session (
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    expires_at BIGINT NOT NULL,
    PRIMARY KEY (token_hash),
    KEY idx_agent_session_user_expiry (user_id, expires_at),
    CONSTRAINT fk_agent_session_user FOREIGN KEY (user_id) REFERENCES agent_user (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_conversation (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    assistant_type ENUM('java','general') NOT NULL,
    title VARCHAR(160) NOT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    legacy_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (id),
    KEY idx_agent_conversation_user (user_id, updated_at, id),
    UNIQUE KEY uk_agent_conversation_legacy (user_id, legacy_id),
    CONSTRAINT fk_agent_conversation_user FOREIGN KEY (user_id) REFERENCES agent_user (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_turn (
    conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    question TEXT NOT NULL,
    reply JSON NULL,
    include_in_context TINYINT(1) NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (conversation_id, id),
    KEY idx_agent_turn_created (conversation_id, created_at, id),
    KEY idx_agent_turn_context (conversation_id, include_in_context, created_at, id),
    CONSTRAINT fk_agent_turn_conversation FOREIGN KEY (conversation_id) REFERENCES agent_conversation (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_answer_revision (
    conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    turn_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_no INT NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reply JSON NULL,
    include_in_context TINYINT(1) NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (conversation_id, turn_id, revision_no),
    UNIQUE KEY uk_agent_answer_request (conversation_id, turn_id, request_id),
    KEY idx_agent_answer_context (conversation_id, turn_id, include_in_context, revision_no),
    CONSTRAINT fk_agent_answer_turn FOREIGN KEY (conversation_id, turn_id)
        REFERENCES agent_turn (conversation_id, id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_answer_feedback (
    conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    turn_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_no INT NOT NULL,
    rating TINYINT NOT NULL DEFAULT 0,
    note VARCHAR(1000) NOT NULL DEFAULT '',
    PRIMARY KEY (conversation_id, turn_id, revision_no),
    CONSTRAINT fk_agent_feedback_turn FOREIGN KEY (conversation_id, turn_id)
        REFERENCES agent_turn (conversation_id, id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_answer_share (
    conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    turn_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_no INT NOT NULL,
    token CHAR(43) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (conversation_id, turn_id, revision_no),
    UNIQUE KEY uk_agent_answer_share_token (token),
    CONSTRAINT fk_agent_share_turn FOREIGN KEY (conversation_id, turn_id)
        REFERENCES agent_turn (conversation_id, id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS agent_knowledge_base (
    id CHAR(36) NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(80) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    UNIQUE KEY uk_kb_owner_name (user_id, name),
    FOREIGN KEY (user_id) REFERENCES agent_user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_knowledge_category (
    id CHAR(36) NOT NULL PRIMARY KEY,
    base_id CHAR(36) NOT NULL,
    name VARCHAR(80) NOT NULL,
    UNIQUE KEY uk_category_name (base_id, name),
    FOREIGN KEY (base_id) REFERENCES agent_knowledge_base(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_knowledge_document (
    id CHAR(36) NOT NULL PRIMARY KEY,
    base_id CHAR(36) NOT NULL,
    category_id CHAR(36) NULL,
    title VARCHAR(255) NOT NULL,
    kind VARCHAR(12) NOT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at BIGINT NOT NULL,
    embedding_model VARCHAR(255) NULL,
    KEY idx_kb_docs (base_id, enabled),
    FOREIGN KEY (base_id) REFERENCES agent_knowledge_base(id) ON DELETE CASCADE,
    FOREIGN KEY (category_id) REFERENCES agent_knowledge_category(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_knowledge_chunk (
    id CHAR(36) NOT NULL PRIMARY KEY,
    document_id CHAR(36) NOT NULL,
    position_no INT NOT NULL,
    content TEXT NOT NULL,
    UNIQUE KEY uk_doc_chunk (document_id, position_no),
    FOREIGN KEY (document_id) REFERENCES agent_knowledge_document(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
