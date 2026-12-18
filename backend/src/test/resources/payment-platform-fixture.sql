-- Records for the payment platform pack's tests, written for them with made-up ids. Account a moved from plan basic to
-- pro on 2026-03-05, and many of its records changed on that day, so a lookup at 2026-03-03 sees them as they were
-- before. Account b has a payment of its own; account c is on a plan with no retention period. The tests set the
-- retention to basic=7d,pro=30d.
INSERT INTO payment_platform.account VALUES
  ('acct_fixture_a', 'Harbour Ferries', 'eu', 'v2', 'active', 'pro', '2025-10-01T00:00:00Z', '2025-10-01T00:00:00Z', '2026-03-05T00:00:00Z'),
  ('acct_fixture_b', 'Hill Ferries', 'us', 'v1', 'not_enabled', 'basic', '2025-10-01T00:00:00Z', '2025-10-01T00:00:00Z', '2025-10-01T00:00:00Z'),
  ('acct_fixture_c', 'Cliff Ferries', 'us', 'v1', 'active', 'enterprise', '2025-10-01T00:00:00Z', '2025-10-01T00:00:00Z', '2025-10-01T00:00:00Z'),
  ('acct_fixture_d', 'Dune Ferries', 'us', 'v1', 'active', 'enterprise', '2025-10-01T00:00:00Z', '2025-10-01T00:00:00Z', '2026-03-10T00:00:00Z'),
  ('acct_fixture_late', 'Late Ferries', 'us', 'v1', 'active', 'basic', '2026-04-01T00:00:00Z', '2026-04-01T00:00:00Z', '2026-04-01T00:00:00Z');

INSERT INTO payment_platform.plan_change VALUES
  ('pc_fixture_1', 'acct_fixture_a', 'basic', 'pro', '2026-03-04T00:00:00Z', '2026-03-05T00:00:00Z', 'effective'),
  -- requested on 2026-03-01 for 2026-03-20, and canceled at a time the records do not give.
  ('pc_fixture_2', 'acct_fixture_b', 'basic', 'pro', '2026-03-01T00:00:00Z', '2026-03-20T00:00:00Z', 'canceled'),
  -- account d moved to a plan with no retention period on 2026-03-10.
  ('pc_fixture_3', 'acct_fixture_d', 'basic', 'enterprise', '2026-03-09T00:00:00Z', '2026-03-10T00:00:00Z', 'effective');

INSERT INTO payment_platform.feature_flag VALUES
  ('acct_fixture_a', 'production', 'beta_dashboard', false, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z'),
  ('acct_fixture_a', 'production', 'instant_refunds', true, '2026-03-05T00:00:00Z', '2026-03-05T00:00:00Z');

-- key 2 was replaced by key 3 on 2026-03-04; key 4 was revoked on 2026-03-05.
INSERT INTO payment_platform.api_key VALUES
  ('key_fixture_1', 'acct_fixture_a', 'production', 'secret', 'sk_live', 'fp_1', '["payments:write"]', 'active', '2026-01-01T00:00:00Z', NULL, NULL, NULL),
  ('key_fixture_2', 'acct_fixture_a', 'production', 'secret', 'sk_live', 'fp_2', '[]', 'expiring', '2026-01-02T00:00:00Z', '2026-03-11T00:00:00Z', NULL, 'key_fixture_3'),
  ('key_fixture_3', 'acct_fixture_a', 'production', 'secret', 'sk_live', 'fp_3', '[]', 'active', '2026-03-04T00:00:00Z', NULL, NULL, NULL),
  ('key_fixture_4', 'acct_fixture_a', 'production', 'publishable', 'pk_live', 'fp_4', '[]', 'revoked', '2026-01-03T00:00:00Z', NULL, '2026-03-05T00:00:00Z', NULL);

-- customer 1 changed its email on 2026-03-05; customer 2 was deleted that day.
INSERT INTO payment_platform.customer VALUES
  ('cus_fixture_1', 'acct_fixture_a', 'production', 'new@example.com', 'Nora North', '{"tier": "gold"}', 'active', '2026-01-10T00:00:00Z', '2026-03-05T00:00:00Z', NULL),
  ('cus_fixture_2', 'acct_fixture_a', 'production', NULL, NULL, '{}', 'deleted', '2026-01-11T00:00:00Z', '2026-03-05T00:00:00Z', '2026-03-05T00:00:00Z'),
  ('cus_fixture_3', 'acct_fixture_a', 'production', 'Sea@Example.com', 'Sam Sea', '{}', 'active', '2026-01-12T00:00:00Z', '2026-01-12T00:00:00Z', NULL);

-- payment 2 was created on 2026-03-01 and settled only on 2026-03-03.
INSERT INTO payment_platform.payment VALUES
  ('pay_fixture_1', 'acct_fixture_a', 'production', 'cus_fixture_1', 1000, 'eur', 'succeeded', 'v2', NULL, NULL, NULL, 'req_fixture_1', '2026-03-02T10:00:00Z', '2026-03-02T10:00:05Z', '2026-03-02T10:00:05Z', '2026-03-02T10:00:05Z'),
  ('pay_fixture_2', 'acct_fixture_a', 'production', 'cus_fixture_1', 2000, 'eur', 'succeeded', 'v2', NULL, NULL, NULL, NULL, '2026-03-01T12:00:00Z', '2026-03-03T00:00:00Z', '2026-03-03T00:00:00Z', '2026-03-03T00:00:00Z'),
  ('pay_fixture_3', 'acct_fixture_b', 'production', NULL, 500, 'usd', 'succeeded', 'v1', NULL, NULL, NULL, NULL, '2026-02-01T00:00:00Z', '2026-02-01T00:00:01Z', '2026-02-01T00:00:01Z', '2026-02-01T00:00:01Z'),
  ('pay_fixture_5', 'acct_fixture_a', 'production', 'cus_fixture_3', 700, 'eur', 'failed', 'v2', NULL, 'card_declined', 'issuer', NULL, '2026-03-02T11:00:00Z', '2026-03-02T11:00:03Z', NULL, '2026-03-02T11:00:03Z'),
  ('pay_fixture_6', 'acct_fixture_a', 'production', 'cus_fixture_1', 1500, 'eur', 'failed', 'v2', NULL, 'insufficient_funds', 'issuer', NULL, '2026-02-24T02:00:00Z', '2026-02-24T02:00:01Z', NULL, '2026-02-24T02:00:01Z'),
  ('pay_fixture_7', 'acct_fixture_a', 'production', 'cus_fixture_1', 1500, 'eur', 'succeeded', 'v2', NULL, NULL, NULL, NULL, '2026-02-27T00:00:00Z', '2026-02-27T00:00:01Z', '2026-02-27T00:00:01Z', '2026-02-27T00:00:01Z');

-- refund 1 was created on 2026-03-03 and succeeded on 2026-03-04; refund 2 was created then too and failed on
-- 2026-03-04.
INSERT INTO payment_platform.refund VALUES
  ('re_fixture_1', 'pay_fixture_1', 'acct_fixture_a', 'production', 400, 'eur', 'succeeded', 'standard', NULL, NULL, '2026-03-03T00:00:00Z', '2026-03-04T00:00:00Z', '2026-03-04T00:00:00Z'),
  ('re_fixture_2', 'pay_fixture_7', 'acct_fixture_a', 'production', 300, 'eur', 'failed', 'instant', 'expired_card', NULL, '2026-03-03T00:00:00Z', '2026-03-04T00:00:00Z', '2026-03-04T00:00:00Z');

-- subscription 1 had a trial until 2026-01-24 and was canceled on 2026-03-05.
INSERT INTO payment_platform.subscription VALUES
  ('sub_fixture_1', 'acct_fixture_a', 'production', 'cus_fixture_1', 'canceled', 1500, 'eur', 'month', '2026-01-24T00:00:00Z', false, '2026-02-24T00:00:00Z', '2026-03-24T00:00:00Z', '2026-01-10T00:00:00Z', '2026-03-05T00:00:00Z', '2026-03-05T00:00:00Z');

-- invoice 1 was finalized after its period, failed once and was paid on its second attempt; invoice 2 was
-- finalized an hour into its period.
INSERT INTO payment_platform.invoice VALUES
  ('in_fixture_1', 'sub_fixture_1', 'acct_fixture_a', 'production', 'paid', 1500, 1500, 'eur', '2026-01-24T00:00:00Z', '2026-02-24T00:00:00Z', '2026-02-24T01:00:00Z', '2026-02-27T00:00:01Z'),
  ('in_fixture_2', 'sub_fixture_1', 'acct_fixture_a', 'production', 'open', 1500, 0, 'eur', '2026-03-01T00:00:00Z', '2026-04-01T00:00:00Z', '2026-03-01T01:00:00Z', NULL);
INSERT INTO payment_platform.invoice_payment_attempt VALUES
  ('in_fixture_1', 1, 'pay_fixture_6', '2026-02-24T02:00:00Z', '2026-02-24T02:00:00Z', 'failed'),
  ('in_fixture_1', 2, 'pay_fixture_7', '2026-02-27T00:00:00Z', '2026-02-27T00:00:00Z', 'succeeded');

INSERT INTO payment_platform.event VALUES
  ('evt_fixture_old', 'acct_fixture_a', 'production', 'payment.failed', 'v2', 'payment', 'pay_fixture_6', '2026-02-20T00:00:00Z', 'hash_0', NULL),
  ('evt_fixture_1', 'acct_fixture_a', 'production', 'payment.succeeded', 'v2', 'payment', 'pay_fixture_1', '2026-03-02T10:00:06Z', 'hash_1', 'req_fixture_1');

-- endpoint 1 was disabled on 2026-03-05.
INSERT INTO payment_platform.webhook_endpoint VALUES
  ('we_fixture_1', 'acct_fixture_a', 'production', 'hooks.example.com', 'path_1', 'disabled', 'v2', 2, 'sf_2', 'standard', '2026-01-05T00:00:00Z', '2026-03-05T00:00:00Z', '2026-03-05T00:00:00Z'),
  ('we_fixture_2', 'acct_fixture_a', 'production', 'hooks.example.com', 'path_2', 'enabled', 'v2', 1, 'sf_1', 'standard', '2026-01-06T00:00:00Z', '2026-01-06T00:00:00Z', NULL);

-- delivery 1 was retried twice and delivered on its third attempt, at 10:20; delivery old was tried twice on
-- 2026-02-20 and then given up.
INSERT INTO payment_platform.webhook_delivery VALUES
  ('whd_fixture_old', 'evt_fixture_old', 'we_fixture_2', 'exhausted', 2, '2026-02-20T00:00:01Z', '2026-02-20T01:00:00Z', NULL, NULL, 'max_attempts'),
  ('whd_fixture_1', 'evt_fixture_1', 'we_fixture_2', 'delivered', 3, '2026-03-02T10:00:07Z', '2026-03-02T10:20:00Z', NULL, '2026-03-02T10:20:00Z', 'delivered');
INSERT INTO payment_platform.webhook_delivery_attempt VALUES
  ('att_fixture_old_1', 'whd_fixture_old', 'evt_fixture_old', 'we_fixture_2', 1, '2026-02-20T00:00:01Z', 500, 100, 'server_error', 'endpoint_error', 1, '2026-02-20T00:00:01Z', '{"verified": true}', '2026-02-20T01:00:00Z', 'retrying'),
  ('att_fixture_old_2', 'whd_fixture_old', 'evt_fixture_old', 'we_fixture_2', 2, '2026-02-20T01:00:00Z', 500, 100, 'server_error', 'endpoint_error', 1, '2026-02-20T01:00:00Z', '{"verified": true}', NULL, 'retrying'),
  ('att_fixture_1', 'whd_fixture_1', 'evt_fixture_1', 'we_fixture_2', 1, '2026-03-02T10:00:07Z', 500, 120, 'server_error', 'endpoint_error', 1, '2026-03-02T10:00:07Z', '{"verified": true}', '2026-03-02T10:05:00Z', 'retrying'),
  ('att_fixture_2', 'whd_fixture_1', 'evt_fixture_1', 'we_fixture_2', 2, '2026-03-02T10:05:00Z', 503, 90, 'server_error', 'endpoint_error', 1, '2026-03-02T10:05:00Z', '{"verified": true}', '2026-03-02T10:20:00Z', 'retrying'),
  ('att_fixture_3', 'whd_fixture_1', 'evt_fixture_1', 'we_fixture_2', 3, '2026-03-02T10:20:00Z', 200, 80, 'ok', NULL, 1, '2026-03-02T10:20:00Z', '{"verified": true}', NULL, 'delivered');

-- 51 requests of account a, one a minute from 09:00 to 09:50 on 2026-03-02; every tenth failed with a 500. Request
-- old_1 was made on 2026-02-20, ten days before 2026-03-02, and mid_1 on 2026-02-25; request 2 started at 09:59
-- and failed at 10:00:30; accounts c and d have one request each.
INSERT INTO payment_platform.api_request
SELECT 'req_fixture_w' || lpad(n::text, 2, '0'), 'acct_fixture_a', 'production', 'payments', 'eu', 'POST', '/v1/payments', 'v2',
       '2026-03-02T09:00:00Z'::timestamptz + make_interval(mins => n),
       '2026-03-02T09:00:00Z'::timestamptz + make_interval(mins => n, secs => 1),
       CASE WHEN n % 10 = 5 THEN 500 ELSE 200 END, CASE WHEN n % 10 = 5 THEN 'internal_error' END, 100,
       NULL, NULL, NULL, '{}'
FROM generate_series(0, 50) AS n;
INSERT INTO payment_platform.api_request VALUES
  ('req_fixture_1', 'acct_fixture_a', 'production', 'payments', 'eu', 'POST', '/v1/payments', 'v2', '2026-03-02T09:59:59Z', '2026-03-02T10:00:05Z', 200, NULL, 6000, 'payment', 'pay_fixture_1', NULL, '{"idempotent": false}'),
  ('req_fixture_2', 'acct_fixture_a', 'production', 'payments', 'eu', 'POST', '/v1/payments', 'v2', '2026-03-02T09:59:00Z', '2026-03-02T10:00:30Z', 500, 'internal_error', 90000, NULL, NULL, NULL, '{}'),
  ('req_fixture_mid_1', 'acct_fixture_a', 'production', 'payments', 'eu', 'GET', '/v1/payments/{id}', 'v2', '2026-02-25T09:00:00Z', '2026-02-25T09:00:01Z', 200, NULL, 50, 'payment', 'pay_fixture_6', NULL, '{}'),
  ('req_fixture_d_1', 'acct_fixture_d', 'production', 'payments', 'us', 'GET', '/v1/payments', 'v1', '2026-03-04T09:00:00Z', '2026-03-04T09:00:01Z', 200, NULL, 50, NULL, NULL, NULL, '{}'),
  ('req_fixture_old_1', 'acct_fixture_a', 'production', 'payments', 'eu', 'GET', '/v1/payments/{id}', 'v2', '2026-02-20T09:00:00Z', '2026-02-20T09:00:01Z', 200, NULL, 50, 'payment', 'pay_fixture_6', NULL, '{}'),
  ('req_fixture_c_1', 'acct_fixture_c', 'production', 'payments', 'us', 'GET', '/v1/payments', 'v1', '2026-03-02T09:00:00Z', '2026-03-02T09:00:01Z', 200, NULL, 50, NULL, NULL, NULL, '{}');

-- Hourly usage of account a on 2026-03-02, and one hour on 2026-02-20.
INSERT INTO payment_platform.usage_bucket VALUES
  ('runtime:usage:acct_fixture_a:production:2026-02-20T09', 'acct_fixture_a', 'production', '2026-02-20T09:00:00Z', 3600, 'basic', 1, 1, 0, 0, 1),
  ('runtime:usage:acct_fixture_a:production:2026-03-02T09', 'acct_fixture_a', 'production', '2026-03-02T09:00:00Z', 3600, 'basic', 51, 46, 5, 0, 3),
  ('runtime:usage:acct_fixture_a:production:2026-03-02T10', 'acct_fixture_a', 'production', '2026-03-02T10:00:00Z', 3600, 'basic', 1, 1, 0, 0, 1);

-- incident 1 started at 08:00 on 2026-03-02, was identified at 08:30 and resolved at 12:00; incident 2 was a month
-- earlier.
INSERT INTO payment_platform.service_incident VALUES
  ('inc_fixture_1', 'payments', 'eu', 'resolved', 'degraded', '["internal_error"]', '2026-03-02T08:00:00Z', '2026-03-02T08:30:00Z', '2026-03-02T12:00:00Z',
   '[{"at": "2026-03-02T08:00:00Z", "status": "investigating"}, {"at": "2026-03-02T08:30:00Z", "status": "identified"}, {"at": "2026-03-02T12:00:00Z", "status": "resolved"}]'),
  ('inc_fixture_2', 'payments', 'us', 'resolved', 'outage', '[]', '2026-02-01T00:00:00Z', '2026-02-01T01:00:00Z', '2026-02-01T05:00:00Z',
   '[{"at": "2026-02-01T00:00:00Z", "status": "investigating"}, {"at": "2026-02-01T05:00:00Z", "status": "resolved"}]');
