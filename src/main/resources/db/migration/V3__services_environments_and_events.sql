CREATE TABLE services (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    slug VARCHAR(80) NOT NULL,
    description VARCHAR(1000),
    application_type VARCHAR(20) NOT NULL CHECK (application_type IN ('BACKEND', 'FRONTEND', 'MOBILE', 'WORKER', 'OTHER')),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'PAUSED', 'ARCHIVED')),
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_services_org_slug UNIQUE (organization_id, slug),
    CONSTRAINT uq_services_org_id UNIQUE (organization_id, id)
);
CREATE INDEX ix_services_org_created ON services (organization_id, created_at DESC);
CREATE INDEX ix_services_org_status ON services (organization_id, status, name);
CREATE UNIQUE INDEX uq_services_org_name_lower ON services (organization_id, lower(name));

CREATE TABLE environments (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    service_id UUID NOT NULL,
    name VARCHAR(80) NOT NULL,
    slug VARCHAR(80) NOT NULL,
    description VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_environments_service FOREIGN KEY (organization_id, service_id) REFERENCES services(organization_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_environments_service_slug UNIQUE (service_id, slug),
    CONSTRAINT uq_environments_org_service_id UNIQUE (organization_id, service_id, id)
);
CREATE INDEX ix_environments_org_service ON environments (organization_id, service_id, status);

CREATE TABLE service_api_keys (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    service_id UUID NOT NULL,
    environment_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    key_prefix VARCHAR(80) NOT NULL UNIQUE,
    key_hash CHAR(64) NOT NULL UNIQUE,
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT fk_api_keys_environment FOREIGN KEY (organization_id, service_id, environment_id)
      REFERENCES environments(organization_id, service_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_api_keys_scope ON service_api_keys (organization_id, service_id, environment_id);
CREATE INDEX ix_api_keys_active_prefix ON service_api_keys (key_prefix) WHERE revoked_at IS NULL;

CREATE TABLE events (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    service_id UUID NOT NULL,
    environment_id UUID NOT NULL,
    api_key_id UUID NOT NULL REFERENCES service_api_keys(id) ON DELETE RESTRICT,
    external_event_id VARCHAR(200),
    event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('ERROR', 'EXCEPTION', 'WARNING', 'LOG', 'CUSTOM')),
    severity VARCHAR(20) NOT NULL CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO')),
    message VARCHAR(2000) NOT NULL,
    source VARCHAR(200) NOT NULL,
    event_timestamp TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    fingerprint VARCHAR(200),
    exception_name VARCHAR(300),
    stack_trace VARCHAR(48000),
    request_id VARCHAR(200),
    trace_id VARCHAR(200),
    hostname VARCHAR(255),
    application_version VARCHAR(120),
    tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT fk_events_environment FOREIGN KEY (organization_id, service_id, environment_id)
      REFERENCES environments(organization_id, service_id, id) ON DELETE RESTRICT
);
CREATE UNIQUE INDEX uq_events_external_id ON events (service_id, environment_id, external_event_id) WHERE external_event_id IS NOT NULL;
CREATE INDEX ix_events_org_received ON events (organization_id, received_at DESC, id DESC);
CREATE INDEX ix_events_service_environment_time ON events (organization_id, service_id, environment_id, event_timestamp DESC, id DESC);
CREATE INDEX ix_events_org_severity_time ON events (organization_id, severity, event_timestamp DESC);
CREATE INDEX ix_events_org_type_time ON events (organization_id, event_type, event_timestamp DESC);
