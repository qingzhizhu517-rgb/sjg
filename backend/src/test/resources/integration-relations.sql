-- 仅用于隔离测试，按 schema.sql、V4、V5、V27 添加与写入和级联有关的约束。
ALTER TABLE poem
    ADD FOREIGN KEY (poet_id) REFERENCES poet(id),
    ADD FOREIGN KEY (spot_id) REFERENCES scenic_spot(id);
ALTER TABLE poem_analysis ADD FOREIGN KEY (poem_id) REFERENCES poem(id);
ALTER TABLE content_source_link
    ADD UNIQUE KEY uk_entity_source_locator (entity_type, entity_id, source_document_id, locator),
    ADD FOREIGN KEY (source_document_id) REFERENCES source_document(id) ON DELETE CASCADE;
CREATE TABLE poem_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    poem_id BIGINT NOT NULL,
    event_id BIGINT NOT NULL,
    UNIQUE KEY uk_poem_event (poem_id, event_id),
    FOREIGN KEY (poem_id) REFERENCES poem(id),
    FOREIGN KEY (event_id) REFERENCES event(id)
);
CREATE TABLE poet_relation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    poet_a_id BIGINT NOT NULL,
    poet_b_id BIGINT NOT NULL,
    relation_type VARCHAR(16) NOT NULL,
    description VARCHAR(128),
    source VARCHAR(16) NOT NULL DEFAULT 'seed',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_pair_type (poet_a_id, poet_b_id, relation_type),
    KEY idx_poet_a (poet_a_id),
    KEY idx_poet_b (poet_b_id)
);
