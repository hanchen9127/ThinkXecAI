package com.thinkxecai.datatool.payment;

import static com.thinkxecai.datatool.payment.PlatformDatabase.NOT_KNOWN;
import static com.thinkxecai.datatool.payment.PlatformDatabase.known;
import static com.thinkxecai.datatool.payment.PlatformDatabase.until;

import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolParameter;
import com.thinkxecai.datatool.DataToolResult;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** The group {@code query_accounts}: an account, its API keys, its feature flags and its plan changes. */
final class AccountTools {

    static final String GROUP = "query_accounts";

    /**
     * The plan of the account {@code a} at {@code :t}: the plan of the latest change in effect by then; with none, the
     * plan the earliest later change left; with none, its current plan.
     */
    static final String PLAN_AT = """
            COALESCE(
              (SELECT c.to_plan FROM payment_platform.plan_change c
                WHERE c.account_id = a.account_id AND c.effective_at <= :t AND c.status <> 'canceled'
                ORDER BY c.effective_at DESC, c.plan_change_id DESC LIMIT 1),
              (SELECT c.from_plan FROM payment_platform.plan_change c
                WHERE c.account_id = a.account_id AND c.effective_at > :t AND c.status <> 'canceled'
                ORDER BY c.effective_at, c.plan_change_id LIMIT 1),
              a.current_plan)""";

    private static final String ACCOUNT = "SELECT 'sql:account:' || a.account_id AS \"evidenceId\", a.account_id, "
            + known("a.name", "name", "a.updated_at > :t") + ", "
            + known("a.primary_region", "primary_region", "a.updated_at > :t") + ", "
            + known("a.default_api_version", "default_api_version", "a.updated_at > :t") + ", "
            + known("a.production_status", "production_status", "a.updated_at > :t") + ", "
            + PLAN_AT + " AS current_plan, a.billing_cycle_anchor, a.created_at, "
            + known("a.updated_at", "updated_at", "a.updated_at > :t")
            + " FROM payment_platform.account a WHERE a.account_id = :a AND a.created_at <= :t";

    private static final String API_KEYS = "SELECT * FROM (SELECT 'sql:api_key:' || k.key_id AS \"evidenceId\","
            + " k.key_id, k.environment, k.key_type, k.key_prefix, k.key_fingerprint, k.scopes,"
            + " CASE WHEN k.revoked_at <= :t THEN 'revoked' WHEN k.status = 'active' THEN 'active'"
            + " WHEN r.created_at <= :t THEN 'expiring' WHEN r.created_at > :t THEN 'active'"
            + " ELSE '" + NOT_KNOWN + "' END AS status,"
            + " k.created_at, CASE WHEN r.key_id IS NULL OR r.created_at <= :t THEN k.expires_at END AS expires_at, "
            + until("k.revoked_at", "revoked_at") + ","
            + " CASE WHEN r.created_at <= :t THEN k.replaced_by_key_id END AS replaced_by_key_id"
            + " FROM payment_platform.api_key k LEFT JOIN payment_platform.api_key r ON r.key_id = k.replaced_by_key_id"
            + " WHERE k.account_id = :a AND k.environment = :e AND k.created_at <= :t) x"
            + " WHERE (CAST(:status AS text) IS NULL OR x.status = :status)"
            + " ORDER BY x.created_at DESC, x.key_id DESC LIMIT :lim";

    private static final String FLAG_LATER = "(f.effective_at > :t OR f.updated_at > :t)";

    private static final String FLAGS = "SELECT 'sql:feature_flag:' || f.account_id || ':' || f.environment || ':'"
            + " || f.feature_name AS \"evidenceId\", f.feature_name, "
            + known("f.enabled", "enabled", FLAG_LATER) + ", "
            + known("f.effective_at", "effective_at", "f.effective_at > :t") + ", "
            + known("f.updated_at", "updated_at", "f.updated_at > :t")
            + " FROM payment_platform.feature_flag f WHERE f.account_id = :a AND f.environment = :e"
            + " ORDER BY f.feature_name LIMIT :lim";

    /**
     * Plan changes requested by the time. One in effect later was scheduled then; one canceled and due later has no
     * time of its cancellation, so its status then is not known.
     */
    private static final String PLAN_CHANGES = "SELECT 'sql:account_plan:' || c.plan_change_id AS \"evidenceId\","
            + " c.plan_change_id, c.from_plan, c.to_plan, c.requested_at, c.effective_at,"
            + " CASE WHEN c.status = 'effective' AND c.effective_at > :t THEN 'scheduled'"
            + " WHEN c.status = 'canceled' AND c.effective_at > :t THEN '" + NOT_KNOWN + "' ELSE c.status END AS status"
            + " FROM payment_platform.plan_change c WHERE c.account_id = :a AND c.requested_at <= :t"
            + " ORDER BY c.requested_at DESC, c.plan_change_id DESC LIMIT :lim";

    private AccountTools() {
    }

    static List<DataTool> tools(PlatformDatabase db) {
        return List.of(
                PlatformTool.scoped("get_account", GROUP,
                        "An account at the tool's time: its name, region, default API version, production status, and"
                                + " the plan it had then.",
                        List.of(), (arguments, time, now) -> PlatformTool.single(db.read(reader ->
                                reader.rows(ACCOUNT, PlatformTool.scope(arguments, time))))),
                PlatformTool.scoped("list_api_keys", GROUP,
                        "The account's API keys in the environment, newest first, with each key's status then.",
                        List.of(DataToolParameter.optionalEnum("status", List.of("active", "expiring", "revoked"),
                                "Only keys with this status.")),
                        (arguments, time, now) -> {
                            MapSqlParameterSource params = PlatformTool.scope(arguments, time);
                            PlatformTool.optionalText(params, "status", arguments, "status");
                            return DataToolResult.capped(db.read(reader -> reader.rows(API_KEYS, params)));
                        }),
                PlatformTool.scoped("get_feature_flags", GROUP,
                        "The account's feature flags in the environment, by name, with each flag's setting then.",
                        List.of(), (arguments, time, now) -> DataToolResult.capped(db.read(reader ->
                                reader.rows(FLAGS, PlatformTool.scope(arguments, time))))),
                PlatformTool.scoped("get_plan_timeline", GROUP,
                        "The account's plan changes requested by the tool's time, in time order, each scheduled or"
                                + " in effect then.",
                        List.of(), (arguments, time, now) -> PlatformTool.inTimeOrder(db.read(reader ->
                                reader.rows(PLAN_CHANGES, PlatformTool.scope(arguments, time))),
                                DataToolResult.ROW_CAP)));
    }

}
