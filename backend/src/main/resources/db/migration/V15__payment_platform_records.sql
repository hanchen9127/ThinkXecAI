-- The business and runtime records of an imported benchmark release, one table for each kind (ADR 092). Filled by the
-- import, all of them or none, and only read afterwards, by typed tools. Audit data is never stored here.
-- Every table keeps a record as the release has it: its last state, with the timestamps that tell what it was before.
-- No foreign keys: a release may hold a record that points at one it does not have.
CREATE SCHEMA payment_platform;

-- The release whose records the other tables hold; at most one row.
CREATE TABLE payment_platform.loaded_release (
    only_one    BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (only_one),
    release_id  TEXT NOT NULL,
    loaded_at   TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE payment_platform.account (
    account_id            TEXT PRIMARY KEY,
    name                  TEXT NOT NULL,
    primary_region        TEXT NOT NULL,
    default_api_version   TEXT NOT NULL,
    production_status     TEXT NOT NULL CHECK (production_status IN ('not_enabled', 'active', 'suspended')),
    current_plan          TEXT NOT NULL,
    billing_cycle_anchor  TIMESTAMPTZ NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    updated_at            TIMESTAMPTZ NOT NULL
);

CREATE TABLE payment_platform.plan_change (
    plan_change_id  TEXT PRIMARY KEY,
    account_id      TEXT NOT NULL,
    from_plan       TEXT NOT NULL,
    to_plan         TEXT NOT NULL,
    requested_at    TIMESTAMPTZ NOT NULL,
    effective_at    TIMESTAMPTZ NOT NULL,
    status          TEXT NOT NULL
);
CREATE INDEX plan_change_account ON payment_platform.plan_change (account_id);

CREATE TABLE payment_platform.feature_flag (
    account_id    TEXT NOT NULL,
    environment   TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    feature_name  TEXT NOT NULL,
    enabled       BOOLEAN NOT NULL,
    effective_at  TIMESTAMPTZ NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (account_id, environment, feature_name)
);

CREATE TABLE payment_platform.api_key (
    key_id              TEXT PRIMARY KEY,
    account_id          TEXT NOT NULL,
    environment         TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    key_type            TEXT NOT NULL,
    key_prefix          TEXT NOT NULL,
    key_fingerprint     TEXT NOT NULL,
    scopes              JSONB NOT NULL,
    status              TEXT NOT NULL CHECK (status IN ('active', 'expiring', 'revoked')),
    created_at          TIMESTAMPTZ NOT NULL,
    expires_at          TIMESTAMPTZ,
    revoked_at          TIMESTAMPTZ,
    replaced_by_key_id  TEXT
);
CREATE INDEX api_key_account ON payment_platform.api_key (account_id, environment);

CREATE TABLE payment_platform.customer (
    customer_id  TEXT PRIMARY KEY,
    account_id   TEXT NOT NULL,
    environment  TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    email        TEXT,
    name         TEXT,
    metadata     JSONB NOT NULL,
    status       TEXT NOT NULL CHECK (status IN ('active', 'deleted')),
    created_at   TIMESTAMPTZ NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL,
    deleted_at   TIMESTAMPTZ
);
CREATE INDEX customer_account ON payment_platform.customer (account_id, environment, created_at);

-- Amounts are in the currency's smallest unit.
CREATE TABLE payment_platform.payment (
    payment_id                 TEXT PRIMARY KEY,
    account_id                 TEXT NOT NULL,
    environment                TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    customer_id                TEXT,
    amount                     BIGINT NOT NULL,
    currency                   TEXT NOT NULL,
    status                     TEXT NOT NULL
                               CHECK (status IN ('requires_action', 'processing', 'succeeded', 'failed', 'canceled')),
    api_version                TEXT NOT NULL,
    payment_method_profile_id  TEXT,
    failure_code               TEXT,
    failure_category           TEXT,
    created_by_request_id      TEXT,
    created_at                 TIMESTAMPTZ NOT NULL,
    updated_at                 TIMESTAMPTZ NOT NULL,
    succeeded_at               TIMESTAMPTZ,
    terminal_at                TIMESTAMPTZ
);
CREATE INDEX payment_account ON payment_platform.payment (account_id, environment, created_at);

CREATE TABLE payment_platform.refund (
    refund_id              TEXT PRIMARY KEY,
    payment_id             TEXT,
    account_id             TEXT NOT NULL,
    environment            TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    amount                 BIGINT NOT NULL,
    currency               TEXT NOT NULL,
    status                 TEXT NOT NULL CHECK (status IN ('pending', 'succeeded', 'failed', 'canceled')),
    mode                   TEXT NOT NULL CHECK (mode IN ('standard', 'instant')),
    failure_code           TEXT,
    created_by_request_id  TEXT,
    created_at             TIMESTAMPTZ NOT NULL,
    updated_at             TIMESTAMPTZ NOT NULL,
    completed_at           TIMESTAMPTZ
);
CREATE INDEX refund_payment ON payment_platform.refund (payment_id);

CREATE TABLE payment_platform.subscription (
    subscription_id       TEXT PRIMARY KEY,
    account_id            TEXT NOT NULL,
    environment           TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    customer_id           TEXT,
    status                TEXT NOT NULL CHECK (status IN ('trialing', 'active', 'past_due', 'canceled')),
    amount                BIGINT NOT NULL,
    currency              TEXT NOT NULL,
    billing_interval      TEXT NOT NULL,
    trial_end_at          TIMESTAMPTZ,
    cancel_at_period_end  BOOLEAN NOT NULL,
    current_period_start  TIMESTAMPTZ NOT NULL,
    current_period_end    TIMESTAMPTZ NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL,
    updated_at            TIMESTAMPTZ NOT NULL,
    canceled_at           TIMESTAMPTZ
);
CREATE INDEX subscription_account ON payment_platform.subscription (account_id, environment);

CREATE TABLE payment_platform.invoice (
    invoice_id       TEXT PRIMARY KEY,
    subscription_id  TEXT,
    account_id       TEXT NOT NULL,
    environment      TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    status           TEXT NOT NULL CHECK (status IN ('draft', 'open', 'paid', 'uncollectible', 'void')),
    amount_due       BIGINT NOT NULL,
    amount_paid      BIGINT NOT NULL,
    currency         TEXT NOT NULL,
    period_start     TIMESTAMPTZ NOT NULL,
    period_end       TIMESTAMPTZ NOT NULL,
    finalized_at     TIMESTAMPTZ,
    paid_at          TIMESTAMPTZ
);
CREATE INDEX invoice_subscription ON payment_platform.invoice (subscription_id);

CREATE TABLE payment_platform.invoice_payment_attempt (
    invoice_id      TEXT NOT NULL,
    attempt_number  INTEGER NOT NULL,
    payment_id      TEXT NOT NULL,
    scheduled_at    TIMESTAMPTZ NOT NULL,
    executed_at     TIMESTAMPTZ NOT NULL,
    outcome         TEXT NOT NULL,
    PRIMARY KEY (invoice_id, attempt_number)
);

-- Something that happened in an account and is announced to its webhook endpoints.
CREATE TABLE payment_platform.event (
    event_id              TEXT PRIMARY KEY,
    account_id            TEXT NOT NULL,
    environment           TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    event_type            TEXT NOT NULL,
    api_version           TEXT NOT NULL,
    object_type           TEXT,
    object_id             TEXT,
    occurred_at           TIMESTAMPTZ NOT NULL,
    payload_hash          TEXT NOT NULL,
    caused_by_request_id  TEXT
);
CREATE INDEX event_account ON payment_platform.event (account_id, environment, occurred_at);

CREATE TABLE payment_platform.webhook_endpoint (
    endpoint_id         TEXT PRIMARY KEY,
    account_id          TEXT NOT NULL,
    environment         TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    url_host            TEXT NOT NULL,
    url_path_hash       TEXT NOT NULL,
    status              TEXT NOT NULL CHECK (status IN ('enabled', 'disabled', 'restricted')),
    api_version         TEXT NOT NULL,
    secret_version      INTEGER NOT NULL,
    secret_fingerprint  TEXT NOT NULL,
    retry_policy_id     TEXT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL,
    disabled_at         TIMESTAMPTZ
);
CREATE INDEX webhook_endpoint_account ON payment_platform.webhook_endpoint (account_id, environment);

-- One event sent to one endpoint; its account is the event's.
CREATE TABLE payment_platform.webhook_delivery (
    delivery_id       TEXT PRIMARY KEY,
    event_id          TEXT,
    endpoint_id       TEXT,
    status            TEXT NOT NULL CHECK (status IN ('pending', 'delivered', 'retrying', 'exhausted', 'canceled')),
    attempt_count     INTEGER NOT NULL,
    first_attempt_at  TIMESTAMPTZ,
    last_attempt_at   TIMESTAMPTZ,
    next_attempt_at   TIMESTAMPTZ,
    delivered_at      TIMESTAMPTZ,
    terminal_reason   TEXT
);
CREATE INDEX webhook_delivery_event ON payment_platform.webhook_delivery (event_id);
CREATE INDEX webhook_delivery_endpoint ON payment_platform.webhook_delivery (endpoint_id);

CREATE TABLE payment_platform.webhook_delivery_attempt (
    attempt_id                 TEXT PRIMARY KEY,
    delivery_id                TEXT NOT NULL,
    event_id                   TEXT NOT NULL,
    endpoint_id                TEXT NOT NULL,
    attempt_number             INTEGER NOT NULL,
    attempted_at               TIMESTAMPTZ NOT NULL,
    http_status                INTEGER NOT NULL,
    latency_ms                 INTEGER NOT NULL,
    response_kind              TEXT NOT NULL,
    error_code                 TEXT,
    secret_version             INTEGER NOT NULL,
    signature_timestamp        TIMESTAMPTZ NOT NULL,
    verification_details       JSONB NOT NULL,
    next_retry_at              TIMESTAMPTZ,
    resulting_delivery_status  TEXT NOT NULL
);
CREATE INDEX webhook_delivery_attempt_delivery ON payment_platform.webhook_delivery_attempt (delivery_id);

CREATE TABLE payment_platform.api_request (
    request_id               TEXT PRIMARY KEY,
    account_id               TEXT NOT NULL,
    environment              TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    service                  TEXT NOT NULL,
    region                   TEXT NOT NULL,
    method                   TEXT NOT NULL,
    route                    TEXT NOT NULL,
    api_version              TEXT NOT NULL,
    started_at               TIMESTAMPTZ NOT NULL,
    completed_at             TIMESTAMPTZ NOT NULL,
    http_status              INTEGER NOT NULL,
    error_code               TEXT,
    latency_ms               INTEGER NOT NULL,
    response_object_type     TEXT,
    response_object_id       TEXT,
    retry_parent_request_id  TEXT,
    request_details          JSONB NOT NULL
);
CREATE INDEX api_request_account ON payment_platform.api_request (account_id, environment, started_at);

-- An account's traffic in one time window. A bucket has no id of its own, so it keeps the benchmark's evidence id.
CREATE TABLE payment_platform.usage_bucket (
    evidence_id               TEXT PRIMARY KEY,
    account_id                TEXT NOT NULL,
    environment               TEXT NOT NULL CHECK (environment IN ('sandbox', 'production')),
    bucket_start              TIMESTAMPTZ NOT NULL,
    bucket_width_seconds      INTEGER NOT NULL,
    plan_effective_at_bucket  TEXT NOT NULL,
    request_count             INTEGER NOT NULL,
    success_count             INTEGER NOT NULL,
    error_count               INTEGER NOT NULL,
    rate_limited_count        INTEGER NOT NULL,
    burst_peak_10s            INTEGER NOT NULL
);
CREATE INDEX usage_bucket_account ON payment_platform.usage_bucket (account_id, environment, bucket_start);

CREATE TABLE payment_platform.service_incident (
    incident_id           TEXT PRIMARY KEY,
    service               TEXT NOT NULL,
    region                TEXT NOT NULL,
    status                TEXT NOT NULL,
    impact                TEXT NOT NULL,
    affected_error_codes  JSONB NOT NULL,
    started_at            TIMESTAMPTZ NOT NULL,
    identified_at         TIMESTAMPTZ NOT NULL,
    resolved_at           TIMESTAMPTZ,
    timeline              JSONB NOT NULL  -- array of {at, status}
);
