CREATE TABLE sla_policies (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000),
    service_id UUID,
    environment_id UUID,
    severity VARCHAR(20) CHECK (severity IS NULL OR severity IN ('CRITICAL','HIGH','MEDIUM','LOW')),
    response_target_seconds INTEGER NOT NULL CHECK (response_target_seconds BETWEEN 60 AND 2592000),
    resolution_target_seconds INTEGER NOT NULL CHECK (resolution_target_seconds BETWEEN 60 AND 7776000),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    effective_from TIMESTAMPTZ NOT NULL,
    timezone VARCHAR(80) NOT NULL DEFAULT 'UTC',
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_sla_policy_org_id UNIQUE (organization_id,id),
    CONSTRAINT fk_sla_policy_service FOREIGN KEY (organization_id,service_id) REFERENCES services(organization_id,id) ON DELETE CASCADE,
    CONSTRAINT fk_sla_policy_environment FOREIGN KEY (organization_id,service_id,environment_id) REFERENCES environments(organization_id,service_id,id) ON DELETE CASCADE,
    CONSTRAINT ck_sla_environment_needs_service CHECK (environment_id IS NULL OR service_id IS NOT NULL)
);
CREATE UNIQUE INDEX uq_sla_policy_org_name ON sla_policies(organization_id,lower(name));
CREATE INDEX ix_sla_policy_match ON sla_policies(organization_id,enabled,effective_from DESC,service_id,environment_id,severity);

CREATE TABLE incident_sla_tracking (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    policy_id UUID NOT NULL,
    policy_name VARCHAR(120) NOT NULL,
    response_target_seconds INTEGER NOT NULL,
    resolution_target_seconds INTEGER NOT NULL,
    response_status VARCHAR(20) NOT NULL CHECK(response_status IN ('ON_TRACK','AT_RISK','BREACHED','MET')),
    resolution_status VARCHAR(20) NOT NULL CHECK(resolution_status IN ('ON_TRACK','AT_RISK','BREACHED','MET')),
    response_breached_at TIMESTAMPTZ,
    resolution_breached_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_incident_sla_incident UNIQUE(organization_id,incident_id),
    CONSTRAINT uq_incident_sla_org_id UNIQUE(organization_id,id),
    CONSTRAINT fk_incident_sla_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE,
    CONSTRAINT fk_incident_sla_policy FOREIGN KEY(organization_id,policy_id) REFERENCES sla_policies(organization_id,id) ON DELETE RESTRICT
);
CREATE INDEX ix_incident_sla_status ON incident_sla_tracking(organization_id,response_status,resolution_status,updated_at DESC);
CREATE INDEX ix_incident_sla_policy ON incident_sla_tracking(organization_id,policy_id,created_at DESC);

CREATE TABLE incident_sla_history (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    tracking_id UUID NOT NULL,
    dimension VARCHAR(12) NOT NULL CHECK(dimension IN ('RESPONSE','RESOLUTION')),
    previous_status VARCHAR(20),
    new_status VARCHAR(20) NOT NULL CHECK(new_status IN ('ON_TRACK','AT_RISK','BREACHED','MET')),
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_sla_history_tracking FOREIGN KEY(organization_id,tracking_id) REFERENCES incident_sla_tracking(organization_id,id) ON DELETE CASCADE,
    CONSTRAINT fk_sla_history_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_incident_sla_history_timeline ON incident_sla_history(organization_id,incident_id,occurred_at,id);

CREATE UNIQUE INDEX IF NOT EXISTS uq_services_org_name_lower ON services(organization_id,lower(name));
