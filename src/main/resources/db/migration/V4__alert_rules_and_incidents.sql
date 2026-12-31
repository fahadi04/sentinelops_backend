CREATE TABLE alert_rules (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    condition_type VARCHAR(32) NOT NULL CHECK (condition_type IN ('ANY_MATCH', 'EVENT_COUNT_THRESHOLD', 'ERROR_RATE_THRESHOLD', 'CRITICAL_EVENT', 'REPEATED_FINGERPRINT')),
    threshold INTEGER NOT NULL DEFAULT 1 CHECK (threshold BETWEEN 1 AND 100000),
    window_seconds INTEGER NOT NULL DEFAULT 300 CHECK (window_seconds BETWEEN 10 AND 86400),
    grouping_window_seconds INTEGER NOT NULL DEFAULT 3600 CHECK (grouping_window_seconds BETWEEN 10 AND 604800),
    event_types JSONB NOT NULL DEFAULT '[]'::jsonb,
    severities JSONB NOT NULL DEFAULT '[]'::jsonb,
    incident_severity VARCHAR(20) NOT NULL CHECK (incident_severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    updated_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_alert_rules_org_id UNIQUE (organization_id, id)
);
CREATE UNIQUE INDEX uq_alert_rules_org_name_lower ON alert_rules (organization_id, lower(name));
CREATE INDEX ix_alert_rules_org_enabled ON alert_rules (organization_id, enabled, updated_at DESC);

CREATE TABLE alert_rule_services (
    organization_id UUID NOT NULL,
    rule_id UUID NOT NULL,
    service_id UUID NOT NULL,
    PRIMARY KEY (rule_id, service_id),
    CONSTRAINT fk_alert_rule_services_rule FOREIGN KEY (organization_id, rule_id) REFERENCES alert_rules(organization_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_alert_rule_services_service FOREIGN KEY (organization_id, service_id) REFERENCES services(organization_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_alert_rule_services_service ON alert_rule_services (organization_id, service_id, rule_id);

CREATE TABLE alert_rule_environments (
    organization_id UUID NOT NULL,
    rule_id UUID NOT NULL,
    service_id UUID NOT NULL,
    environment_id UUID NOT NULL,
    PRIMARY KEY (rule_id, environment_id),
    CONSTRAINT fk_alert_rule_env_rule FOREIGN KEY (organization_id, rule_id) REFERENCES alert_rules(organization_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_alert_rule_env_environment FOREIGN KEY (organization_id, service_id, environment_id) REFERENCES environments(organization_id, service_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_alert_rule_environments_environment ON alert_rule_environments (organization_id, environment_id, rule_id);

CREATE TABLE incidents (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    incident_number BIGINT NOT NULL,
    title VARCHAR(300) NOT NULL,
    description VARCHAR(2000),
    service_id UUID NOT NULL,
    environment_id UUID NOT NULL,
    alert_rule_id UUID,
    fingerprint CHAR(64) NOT NULL,
    severity VARCHAR(20) NOT NULL CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    status VARCHAR(20) NOT NULL CHECK (status IN ('TRIGGERED', 'ACKNOWLEDGED', 'INVESTIGATING', 'RESOLVED', 'REOPENED')),
    occurrence_count INTEGER NOT NULL DEFAULT 1 CHECK (occurrence_count >= 1),
    first_seen TIMESTAMPTZ NOT NULL,
    last_seen TIMESTAMPTZ NOT NULL,
    acknowledged_at TIMESTAMPTZ,
    resolved_at TIMESTAMPTZ,
    assignee_id UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_incidents_org_number UNIQUE (organization_id, incident_number),
    CONSTRAINT uq_incidents_org_id UNIQUE (organization_id, id),
    CONSTRAINT fk_incidents_service FOREIGN KEY (organization_id, service_id) REFERENCES services(organization_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_incidents_environment FOREIGN KEY (organization_id, service_id, environment_id) REFERENCES environments(organization_id, service_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_incidents_rule FOREIGN KEY (organization_id, alert_rule_id) REFERENCES alert_rules(organization_id, id) ON DELETE SET NULL (alert_rule_id)
);
CREATE UNIQUE INDEX uq_incidents_active_fingerprint ON incidents (organization_id, service_id, environment_id, fingerprint)
    WHERE status IN ('TRIGGERED', 'ACKNOWLEDGED', 'INVESTIGATING', 'REOPENED');
CREATE INDEX ix_incidents_org_status_last_seen ON incidents (organization_id, status, last_seen DESC, id DESC);
CREATE INDEX ix_incidents_org_severity_created ON incidents (organization_id, severity, created_at DESC);
CREATE INDEX ix_incidents_org_service_env ON incidents (organization_id, service_id, environment_id, created_at DESC);
CREATE INDEX ix_incidents_org_assignee ON incidents (organization_id, assignee_id, status, updated_at DESC);
CREATE INDEX ix_incidents_org_search ON incidents (organization_id, lower(title), lower(incident_number::text));

CREATE UNIQUE INDEX uq_events_org_id ON events (organization_id, id);
CREATE TABLE incident_events (
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    event_id UUID NOT NULL,
    attached_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (incident_id, event_id),
    CONSTRAINT fk_incident_events_incident FOREIGN KEY (organization_id, incident_id) REFERENCES incidents(organization_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_incident_events_event FOREIGN KEY (organization_id, event_id) REFERENCES events(organization_id, id) ON DELETE RESTRICT
);
CREATE INDEX ix_incident_events_recent ON incident_events (organization_id, incident_id, attached_at DESC);

CREATE TABLE incident_assignments (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    assignee_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    changed_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    assigned_at TIMESTAMPTZ NOT NULL,
    unassigned_at TIMESTAMPTZ,
    CONSTRAINT fk_incident_assignments_incident FOREIGN KEY (organization_id, incident_id) REFERENCES incidents(organization_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_incident_assignments_history ON incident_assignments (organization_id, incident_id, assigned_at DESC);

CREATE TABLE incident_comments (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    author_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    body VARCHAR(5000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_incident_comments_incident FOREIGN KEY (organization_id, incident_id) REFERENCES incidents(organization_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_incident_comments_recent ON incident_comments (organization_id, incident_id, created_at DESC);

CREATE TABLE incident_history (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    actor_id UUID REFERENCES users(id) ON DELETE SET NULL,
    action_type VARCHAR(40) NOT NULL CHECK (action_type IN ('CREATED', 'EVENT_ATTACHED', 'SEVERITY_CHANGED', 'STATUS_CHANGED', 'ASSIGNED', 'REASSIGNED', 'UNASSIGNED', 'ACKNOWLEDGED', 'INVESTIGATING', 'COMMENT_ADDED', 'COMMENT_EDITED', 'COMMENT_DELETED', 'RESOLVED', 'REOPENED')),
    previous_value VARCHAR(1000),
    new_value VARCHAR(1000),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_incident_history_incident FOREIGN KEY (organization_id, incident_id) REFERENCES incidents(organization_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_incident_history_timeline ON incident_history (organization_id, incident_id, created_at, id);

CREATE TABLE alert_processing_outbox (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    event_id UUID NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PROCESSING', 'PROCESSED', 'FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL,
    last_error VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_alert_outbox_event FOREIGN KEY (organization_id, event_id) REFERENCES events(organization_id, id) ON DELETE RESTRICT
);
CREATE INDEX ix_alert_outbox_pending ON alert_processing_outbox (next_attempt_at, created_at) WHERE status IN ('PENDING', 'PROCESSING');
