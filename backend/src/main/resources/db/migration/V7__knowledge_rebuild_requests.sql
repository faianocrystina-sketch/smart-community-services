CREATE TABLE knowledge_rebuild_requests (
 knowledge_id BIGINT NOT NULL, version INT NOT NULL, request_key CHAR(36) NOT NULL,
 requested_by BIGINT NOT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(knowledge_id,version,request_key),
 FOREIGN KEY(knowledge_id) REFERENCES knowledge(id), FOREIGN KEY(requested_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
