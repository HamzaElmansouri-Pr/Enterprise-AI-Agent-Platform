-- Forward-only compatibility for the reviewed local model. No row or RLS changes.
ALTER TABLE platform.agent_runs DROP CONSTRAINT agent_runs_model_id_check;
ALTER TABLE platform.agent_runs ADD CONSTRAINT agent_runs_model_id_check
    CHECK (model_id IS NULL OR model_id IN ('gpt-5.4-mini-2026-03-17','ollama:qwen3:8b'));
