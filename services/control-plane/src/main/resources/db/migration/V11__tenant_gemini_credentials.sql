-- Tenant-scoped ciphertext only. Master keys are never stored in PostgreSQL.
CREATE TABLE platform.provider_credentials (
    tenant_id uuid PRIMARY KEY REFERENCES platform.tenants(id),
    provider text NOT NULL DEFAULT 'gemini' CHECK(provider='gemini'),
    model text NOT NULL DEFAULT 'gemini-3.1-flash-lite' CHECK(model='gemini-3.1-flash-lite'),
    key_version integer NOT NULL DEFAULT 1 CHECK(key_version=1),
    nonce bytea NOT NULL CHECK(octet_length(nonce)=12),
    ciphertext bytea NOT NULL CHECK(octet_length(ciphertext) BETWEEN 36 AND 272),
    updated_by uuid NOT NULL REFERENCES platform.users(id),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
ALTER TABLE platform.provider_credentials ENABLE ROW LEVEL SECURITY;
ALTER TABLE platform.provider_credentials FORCE ROW LEVEL SECURITY;
CREATE POLICY provider_credentials_tenant ON platform.provider_credentials
    USING(tenant_id=platform.current_tenant_id())
    WITH CHECK(tenant_id=platform.current_tenant_id());
GRANT SELECT,INSERT,UPDATE,DELETE ON platform.provider_credentials TO eaap_runtime;
ALTER TABLE platform.agent_runs DROP CONSTRAINT agent_runs_model_id_check;
ALTER TABLE platform.agent_runs ADD CONSTRAINT agent_runs_model_id_check
    CHECK(model_id IS NULL OR model_id IN ('gpt-5.4-mini-2026-03-17','ollama:qwen3:8b','gemini-3.1-flash-lite'));
