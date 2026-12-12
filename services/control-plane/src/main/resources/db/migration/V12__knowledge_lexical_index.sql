-- Expression index covers existing and future chunks without rewriting source identity or embeddings.
-- Transactional migration: schedule a maintenance window; index creation blocks writes until commit.
SET LOCAL lock_timeout = '5s';
CREATE INDEX knowledge_chunks_lexical_idx ON platform.knowledge_chunks
    USING gin (to_tsvector('simple'::regconfig, text));
