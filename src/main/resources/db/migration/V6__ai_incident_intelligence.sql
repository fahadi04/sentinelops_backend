CREATE TABLE ai_analyses (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    requested_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    provider VARCHAR(80) NOT NULL,
    model VARCHAR(160) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','PROCESSING','COMPLETED','FAILED','CANCELLED')),
    analysis_version INTEGER NOT NULL CHECK (analysis_version >= 1),
    prompt_version VARCHAR(40) NOT NULL,
    context_hash CHAR(64) NOT NULL,
    context_snapshot JSONB NOT NULL,
    result JSONB,
    error_code VARCHAR(80),
    input_tokens INTEGER,
    output_tokens INTEGER,
    processing_duration_ms BIGINT,
    created_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_ai_analysis_org_id UNIQUE (organization_id,id),
    CONSTRAINT uq_ai_analysis_version UNIQUE (organization_id,incident_id,analysis_version),
    CONSTRAINT fk_ai_analysis_incident FOREIGN KEY (organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_ai_analysis_incident_history ON ai_analyses(organization_id,incident_id,created_at DESC,id DESC);
CREATE UNIQUE INDEX uq_ai_analysis_active_context ON ai_analyses(organization_id,incident_id,context_hash)
    WHERE status IN ('PENDING','PROCESSING','COMPLETED');

CREATE TABLE ai_analysis_jobs (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    analysis_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','PROCESSING','COMPLETED','FAILED','CANCELLED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts INTEGER NOT NULL CHECK (max_attempts BETWEEN 1 AND 10),
    next_attempt_at TIMESTAMPTZ NOT NULL,
    locked_at TIMESTAMPTZ,
    last_error_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_ai_analysis_job UNIQUE (organization_id,analysis_id),
    CONSTRAINT fk_ai_job_analysis FOREIGN KEY (organization_id,analysis_id) REFERENCES ai_analyses(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_ai_jobs_due ON ai_analysis_jobs(next_attempt_at,created_at) WHERE status='PENDING';
CREATE INDEX ix_ai_jobs_stale ON ai_analysis_jobs(locked_at) WHERE status='PROCESSING';

CREATE TABLE ai_conversations (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_ai_conversation_org_incident UNIQUE(organization_id,incident_id),
    CONSTRAINT uq_ai_conversation_org_id UNIQUE(organization_id,id),
    CONSTRAINT fk_ai_conversation_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE
);
CREATE TABLE ai_conversation_messages (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    conversation_id UUID NOT NULL,
    author_id UUID REFERENCES users(id) ON DELETE SET NULL,
    role VARCHAR(16) NOT NULL CHECK(role IN ('USER','ASSISTANT')),
    body VARCHAR(6000) NOT NULL,
    evidence_refs JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_ai_message_conversation FOREIGN KEY(organization_id,conversation_id) REFERENCES ai_conversations(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_ai_messages_history ON ai_conversation_messages(organization_id,conversation_id,created_at,id);

CREATE TABLE ai_usage_records (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    requested_by UUID REFERENCES users(id) ON DELETE SET NULL,
    incident_id UUID,
    analysis_id UUID,
    provider VARCHAR(80) NOT NULL,
    model VARCHAR(160) NOT NULL,
    operation VARCHAR(20) NOT NULL CHECK(operation IN ('ANALYSIS','CHAT')),
    status VARCHAR(20) NOT NULL CHECK(status IN ('SUCCEEDED','FAILED')),
    input_tokens INTEGER,
    output_tokens INTEGER,
    total_tokens INTEGER,
    duration_ms BIGINT NOT NULL,
    estimated_cost NUMERIC(12,6),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_ai_usage_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE SET NULL (incident_id),
    CONSTRAINT fk_ai_usage_analysis FOREIGN KEY(organization_id,analysis_id) REFERENCES ai_analyses(organization_id,id) ON DELETE SET NULL (analysis_id)
);
CREATE INDEX ix_ai_usage_org_created ON ai_usage_records(organization_id,created_at DESC);
CREATE INDEX ix_ai_usage_analysis ON ai_usage_records(organization_id,analysis_id,created_at);
