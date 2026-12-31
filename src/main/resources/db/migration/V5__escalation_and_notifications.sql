CREATE TABLE escalation_policies (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    service_id UUID,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    repeat_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    max_attempts INTEGER NOT NULL DEFAULT 1 CHECK (max_attempts BETWEEN 1 AND 20),
    created_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    updated_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_escalation_policy_org_id UNIQUE (organization_id,id),
    CONSTRAINT fk_escalation_policy_service FOREIGN KEY (organization_id,service_id) REFERENCES services(organization_id,id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uq_escalation_policy_name ON escalation_policies(organization_id,lower(name));
CREATE UNIQUE INDEX uq_escalation_default_policy ON escalation_policies(organization_id) WHERE is_default;
CREATE INDEX ix_escalation_policy_service ON escalation_policies(organization_id,service_id,enabled);

CREATE TABLE escalation_policy_steps (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    policy_id UUID NOT NULL,
    step_order INTEGER NOT NULL CHECK (step_order BETWEEN 1 AND 20),
    delay_seconds INTEGER NOT NULL CHECK (delay_seconds BETWEEN 0 AND 604800),
    target_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_escalation_step_order UNIQUE(policy_id,step_order),
    CONSTRAINT fk_escalation_step_policy FOREIGN KEY (organization_id,policy_id) REFERENCES escalation_policies(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_escalation_steps_policy ON escalation_policy_steps(organization_id,policy_id,step_order);

ALTER TABLE alert_rules ADD COLUMN escalation_policy_id UUID;
ALTER TABLE alert_rules ADD CONSTRAINT fk_alert_rule_escalation_policy FOREIGN KEY(organization_id,escalation_policy_id) REFERENCES escalation_policies(organization_id,id) ON DELETE SET NULL (escalation_policy_id);

CREATE TABLE escalation_executions (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    policy_id UUID,
    cycle_number INTEGER NOT NULL DEFAULT 1 CHECK(cycle_number>=1),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','STOPPED','COMPLETED')),
    current_step INTEGER NOT NULL DEFAULT 0 CHECK(current_step>=0),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count>=0),
    max_attempts INTEGER NOT NULL DEFAULT 1 CHECK(max_attempts BETWEEN 1 AND 20),
    repeat_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    steps_snapshot JSONB NOT NULL,
    next_execution_at TIMESTAMPTZ,
    stopped_reason VARCHAR(40),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_escalation_execution_org_id UNIQUE(organization_id,id),
    CONSTRAINT fk_escalation_execution_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE,
    CONSTRAINT fk_escalation_execution_policy FOREIGN KEY(organization_id,policy_id) REFERENCES escalation_policies(organization_id,id) ON DELETE SET NULL (policy_id)
);
CREATE UNIQUE INDEX uq_escalation_execution_cycle ON escalation_executions(organization_id,incident_id,cycle_number);
CREATE INDEX ix_escalation_execution_due ON escalation_executions(next_execution_at,created_at) WHERE status='ACTIVE';

CREATE TABLE escalation_history (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    incident_id UUID NOT NULL,
    step_order INTEGER NOT NULL,
    recipient_id UUID REFERENCES users(id) ON DELETE SET NULL,
    outcome VARCHAR(24) NOT NULL CHECK(outcome IN ('QUEUED','SUPPRESSED','FAILED','SENT','STOPPED')),
    detail VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_escalation_history_execution FOREIGN KEY(organization_id,execution_id) REFERENCES escalation_executions(organization_id,id) ON DELETE CASCADE,
    CONSTRAINT fk_escalation_history_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_escalation_history_incident ON escalation_history(organization_id,incident_id,created_at,id);

CREATE TABLE notification_preferences (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    in_app_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    email_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    incident_triggered BOOLEAN NOT NULL DEFAULT TRUE,
    assignment_changed BOOLEAN NOT NULL DEFAULT TRUE,
    escalation BOOLEAN NOT NULL DEFAULT TRUE,
    incident_resolved BOOLEAN NOT NULL DEFAULT TRUE,
    incident_reopened BOOLEAN NOT NULL DEFAULT TRUE,
    comments BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_notification_preference_member UNIQUE(organization_id,user_id)
);

CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    incident_id UUID,
    event_type VARCHAR(32) NOT NULL,
    title VARCHAR(200) NOT NULL,
    body VARCHAR(1000) NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL,
    in_app_visible BOOLEAN NOT NULL DEFAULT TRUE,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_notification_org_id UNIQUE(organization_id,id),
    CONSTRAINT uq_notification_idempotency UNIQUE(organization_id,user_id,idempotency_key),
    CONSTRAINT fk_notification_incident FOREIGN KEY(organization_id,incident_id) REFERENCES incidents(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_notifications_user_recent ON notifications(organization_id,user_id,created_at DESC,id DESC);
CREATE INDEX ix_notifications_unread ON notifications(organization_id,user_id,created_at DESC) WHERE read_at IS NULL;

CREATE TABLE notification_deliveries (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    notification_id UUID NOT NULL,
    channel VARCHAR(12) NOT NULL CHECK(channel IN ('IN_APP','EMAIL')),
    status VARCHAR(20) NOT NULL CHECK(status IN ('PENDING','SENDING','SENT','FAILED','RETRYING','SUPPRESSED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts>=0),
    provider_message_id VARCHAR(255),
    provider_response VARCHAR(1000),
    next_attempt_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_notification_delivery_channel UNIQUE(notification_id,channel),
    CONSTRAINT fk_notification_delivery_notification FOREIGN KEY(organization_id,notification_id) REFERENCES notifications(organization_id,id) ON DELETE CASCADE
);
CREATE INDEX ix_notification_delivery_retry ON notification_deliveries(next_attempt_at,updated_at) WHERE status IN ('PENDING','RETRYING','SENDING');
