-- The fixture release's SQLite file, written for these tests: BenchmarkFixture builds it when it copies the fixture, so
-- no binary file is committed. It has every table an import reads, with at least one record and, for each column that
-- may be empty, both cases. Rows marked "fx_hidden" must never be stored by an import.
CREATE TABLE accounts (run_id TEXT, account_id TEXT, name TEXT, primary_region TEXT, default_api_version TEXT, production_status TEXT, current_plan TEXT, billing_cycle_anchor TEXT, created_at TEXT, updated_at TEXT);
INSERT INTO accounts VALUES
  ('run_fx', 'acct_fx_1', 'Harbour Bikes', 'EU', 'v2', 'active', 'Plus', '2026-01-10T00:00:00Z', '2026-01-10T08:00:00Z', '2026-03-01T08:00:00Z'),
  ('run_fx', 'acct_fx_2', 'Hill Bikes', 'EU', 'v1', 'not_enabled', 'Basic', '2026-02-01T00:00:00Z', '2026-02-01T08:00:00Z', '2026-02-01T08:00:00Z');
CREATE TABLE plan_changes (run_id TEXT, plan_change_id TEXT, account_id TEXT, from_plan TEXT, to_plan TEXT, requested_at TEXT, effective_at TEXT, status TEXT);
INSERT INTO plan_changes VALUES ('run_fx', 'pc_fx_1', 'acct_fx_1', 'Basic', 'Plus', '2026-04-05T08:00:00Z', '2026-04-10T00:00:00Z', 'scheduled');
CREATE TABLE feature_flags (run_id TEXT, account_id TEXT, environment TEXT, feature_name TEXT, enabled INTEGER, effective_at TEXT, updated_at TEXT);
INSERT INTO feature_flags VALUES
  ('run_fx', 'acct_fx_1', 'production', 'e_bikes', 1, '2026-03-01T00:00:00Z', '2026-03-01T00:00:00Z'),
  ('run_fx', 'acct_fx_1', 'sandbox', 'e_bikes', 0, '2026-03-01T00:00:00Z', '2026-03-01T00:00:00Z');
CREATE TABLE api_keys (run_id TEXT, key_id TEXT, account_id TEXT, environment TEXT, key_type TEXT, key_prefix TEXT, key_fingerprint TEXT, scopes_json TEXT, status TEXT, created_at TEXT, expires_at TEXT, revoked_at TEXT, replaced_by_key_id TEXT);
INSERT INTO api_keys VALUES
  ('run_fx', 'key_fx_1', 'acct_fx_1', 'production', 'secret', 'fx_live', 'fp_1', '["rides:write"]', 'revoked', '2026-01-10T08:00:00Z', '2026-04-01T00:00:00Z', '2026-04-01T00:00:00Z', 'key_fx_2'),
  ('run_fx', 'key_fx_2', 'acct_fx_1', 'production', 'secret', 'fx_live', 'fp_2', '[]', 'active', '2026-03-30T08:00:00Z', NULL, NULL, NULL);
CREATE TABLE customers (run_id TEXT, customer_id TEXT, account_id TEXT, environment TEXT, email TEXT, name TEXT, metadata_json TEXT, status TEXT, created_at TEXT, updated_at TEXT, deleted_at TEXT);
INSERT INTO customers VALUES
  ('run_fx', 'cus_fx_1', 'acct_fx_1', 'production', 'rider@example.com', 'Rita Rider', '{"helmet": true}', 'active', '2026-02-01T08:00:00Z', '2026-02-01T08:00:00Z', NULL),
  ('run_fx', 'cus_fx_2', 'acct_fx_1', 'production', NULL, NULL, '{}', 'deleted', '2026-02-02T08:00:00Z', '2026-04-08T08:00:00Z', '2026-04-08T08:00:00Z');
CREATE TABLE payments (run_id TEXT, payment_id TEXT, account_id TEXT, environment TEXT, customer_id TEXT, amount INTEGER, currency TEXT, status TEXT, api_version TEXT, payment_method_profile_id TEXT, failure_code TEXT, failure_category TEXT, idempotency_key_hash TEXT, created_by_request_id TEXT, created_at TEXT, updated_at TEXT, succeeded_at TEXT, terminal_at TEXT);
-- The last one belongs to an account the release does not have.
INSERT INTO payments VALUES
  ('run_fx', 'pay_fx_1', 'acct_fx_1', 'production', 'cus_fx_1', 4500, 'EUR', 'succeeded', 'v2', 'pm_fx_1', NULL, NULL, NULL, NULL, '2026-04-01T08:00:00.500Z', '2026-04-01T08:00:02Z', '2026-04-01T08:00:02Z', '2026-04-01T08:00:02Z'),
  ('run_fx', 'pay_fx_2', 'acct_fx_1', 'production', 'cus_fx_1', 5000000000, 'EUR', 'failed', 'v2', NULL, 'card_expired', 'card', NULL, 'req_fx_1', '2026-04-02T09:00:00Z', '2026-04-02T09:00:00Z', NULL, '2026-04-02T09:00:00Z'),
  ('run_fx', 'pay_fx_3', 'acct_fx_404', 'production', NULL, 100, 'EUR', 'processing', 'v2', NULL, NULL, NULL, NULL, NULL, '2026-04-03T09:00:00Z', '2026-04-03T09:00:00Z', NULL, NULL);
CREATE TABLE refunds (run_id TEXT, refund_id TEXT, payment_id TEXT, account_id TEXT, environment TEXT, amount INTEGER, currency TEXT, status TEXT, mode TEXT, failure_code TEXT, created_by_request_id TEXT, created_at TEXT, updated_at TEXT, completed_at TEXT);
INSERT INTO refunds VALUES
  ('run_fx', 'ref_fx_1', 'pay_fx_1', 'acct_fx_1', 'production', 500, 'EUR', 'pending', 'standard', NULL, NULL, '2026-04-04T08:00:00Z', '2026-04-04T08:00:00Z', NULL),
  ('run_fx', 'ref_fx_2', NULL, 'acct_fx_1', 'production', 300, 'EUR', 'failed', 'instant', 'card_expired', 'req_fx_2', '2026-04-05T08:00:00Z', '2026-04-05T08:01:00Z', '2026-04-05T08:01:00Z');
CREATE TABLE subscriptions (run_id TEXT, subscription_id TEXT, account_id TEXT, environment TEXT, customer_id TEXT, status TEXT, amount INTEGER, currency TEXT, interval TEXT, trial_end_at TEXT, cancel_at_period_end INTEGER, current_period_start TEXT, current_period_end TEXT, created_at TEXT, updated_at TEXT, canceled_at TEXT);
INSERT INTO subscriptions VALUES
  ('run_fx', 'sub_fx_1', 'acct_fx_1', 'production', 'cus_fx_1', 'canceled', 900, 'EUR', 'month', NULL, 1, '2026-04-01T00:00:00Z', '2026-05-01T00:00:00Z', '2026-02-01T00:00:00Z', '2026-04-09T00:00:00Z', '2026-04-09T00:00:00Z'),
  ('run_fx', 'sub_fx_2', 'acct_fx_1', 'production', NULL, 'trialing', 900, 'EUR', 'month', '2026-04-20T00:00:00Z', 0, '2026-04-06T00:00:00Z', '2026-05-06T00:00:00Z', '2026-04-06T00:00:00Z', '2026-04-06T00:00:00Z', NULL);
CREATE TABLE invoices (run_id TEXT, invoice_id TEXT, subscription_id TEXT, account_id TEXT, environment TEXT, status TEXT, amount_due INTEGER, amount_paid INTEGER, currency TEXT, period_start TEXT, period_end TEXT, finalized_at TEXT, paid_at TEXT);
INSERT INTO invoices VALUES
  ('run_fx', 'inv_fx_1', 'sub_fx_1', 'acct_fx_1', 'production', 'paid', 900, 900, 'EUR', '2026-03-01T00:00:00Z', '2026-04-01T00:00:00Z', '2026-04-01T00:00:00Z', '2026-04-06T00:00:00Z'),
  ('run_fx', 'inv_fx_2', NULL, 'acct_fx_1', 'production', 'draft', 100, 0, 'EUR', '2026-04-01T00:00:00Z', '2026-05-01T00:00:00Z', NULL, NULL);
CREATE TABLE invoice_payment_attempts (run_id TEXT, invoice_id TEXT, attempt_number INTEGER, payment_id TEXT, scheduled_at TEXT, executed_at TEXT, outcome TEXT);
INSERT INTO invoice_payment_attempts VALUES ('run_fx', 'inv_fx_1', 1, 'pay_fx_2', '2026-04-02T09:00:00Z', '2026-04-02T09:00:00Z', 'failed');
CREATE TABLE events (run_id TEXT, event_id TEXT, account_id TEXT, environment TEXT, event_type TEXT, api_version TEXT, object_type TEXT, object_id TEXT, occurred_at TEXT, payload_hash TEXT, caused_by_request_id TEXT);
INSERT INTO events VALUES
  ('run_fx', 'evt_fx_1', 'acct_fx_1', 'production', 'payment.succeeded', 'v2', 'payment', 'pay_fx_1', '2026-04-01T08:00:02Z', 'hash_1', NULL),
  ('run_fx', 'evt_fx_2', 'acct_fx_1', 'production', 'test.ping', 'v2', NULL, NULL, '2026-04-02T08:00:02Z', 'hash_2', 'req_fx_2');
CREATE TABLE webhook_endpoints (run_id TEXT, endpoint_id TEXT, account_id TEXT, environment TEXT, url_host TEXT, url_path_hash TEXT, status TEXT, api_version TEXT, secret_version INTEGER, secret_fingerprint TEXT, retry_policy_id TEXT, created_at TEXT, updated_at TEXT, disabled_at TEXT);
INSERT INTO webhook_endpoints VALUES
  ('run_fx', 'we_fx_1', 'acct_fx_1', 'production', 'hooks.example.com', 'path_1', 'disabled', 'v2', 1, 'sfp_1', 'retry_fx', '2026-01-10T08:00:00Z', '2026-04-11T08:00:00Z', '2026-04-11T08:00:00Z'),
  ('run_fx', 'we_fx_2', 'acct_fx_1', 'production', 'hooks.example.com', 'path_2', 'enabled', 'v2', 2, 'sfp_2', 'retry_fx', '2026-04-11T08:00:00Z', '2026-04-11T08:00:00Z', NULL);
CREATE TABLE webhook_deliveries (run_id TEXT, delivery_id TEXT, event_id TEXT, endpoint_id TEXT, status TEXT, attempt_count INTEGER, first_attempt_at TEXT, last_attempt_at TEXT, next_attempt_at TEXT, delivered_at TEXT, terminal_reason TEXT);
INSERT INTO webhook_deliveries VALUES
  ('run_fx', 'dlv_fx_1', 'evt_fx_1', 'we_fx_1', 'delivered', 2, '2026-04-01T08:00:05Z', '2026-04-01T08:05:05Z', NULL, '2026-04-01T08:05:05Z', NULL),
  ('run_fx', 'dlv_fx_2', 'evt_fx_2', 'we_fx_1', 'canceled', 0, NULL, NULL, NULL, NULL, 'endpoint_disabled'),
  ('run_fx', 'dlv_fx_3', NULL, NULL, 'retrying', 1, '2026-04-11T09:00:00Z', '2026-04-11T09:00:00Z', '2026-04-11T09:05:00Z', NULL, NULL);
-- Never imported: the audit journal's copy, and the simulator's own table.
CREATE TABLE event_journal (run_id TEXT, event_sequence INTEGER, scenario_id TEXT, payload_json TEXT);
INSERT INTO event_journal VALUES ('run_fx', 1, 'fx_hidden_scenario_1', '{"cause": "fx_hidden_journal"}');
CREATE TABLE scenario_executions (run_id TEXT, scenario_id TEXT, split TEXT);
INSERT INTO scenario_executions VALUES ('run_fx', 'fx_hidden_scenario_1', 'test');
