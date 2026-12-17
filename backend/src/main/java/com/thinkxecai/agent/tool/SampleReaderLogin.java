package com.thinkxecai.agent.tool;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.PGConnection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.List;

/**
 * The database login of {@link DatabaseTool}, which may read the sample shop tables and nothing else (ADR 093).
 * PostgreSQL and its extensions let every login do more than that, so some rights are also taken from everyone who is
 * not a superuser, in this database: see {@link #closeWhatEveryLoginMayUse()}.
 * <p>
 * It is made ready at every startup rather than in a migration: a PostgreSQL login belongs to the server, so a
 * database restored on another server has the migration's history but not the login. The {@link JdbcTemplate} it uses
 * exists only after the migrations have run, so the tables are there.
 */
@Slf4j
@Component
class SampleReaderLogin {

    static final String USERNAME = "thinkxecai_sample_reader";

    /** Named one by one: a table added later is closed to the model until it is listed here. */
    static final List<String> TABLES = List.of(
            "t_role", "t_app_user", "t_user_role", "t_product_category", "t_product", "t_product_category_relation",
            "t_order_header", "t_order_item", "t_payment", "t_shipment", "t_comment_topic", "t_comment",
            "t_comment_topic_mapping", "t_comment_summary_daily", "t_system_kv");

    /** Any number, the same in every backend: those starting at once on one database take turns. Seen by the tests. */
    static final long LOCK = 93_000_001L;

    /** The lock holds within one database but the login belongs to the server, so a backend on another can interfere. */
    private static final int ATTEMPTS = 5;
    private static final long PAUSE_MILLIS = 200;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final String username;
    private final String password;

    @Autowired
    SampleReaderLogin(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate,
                      DataSourceProperties dataSource) {
        this(jdbcTemplate, transactionTemplate, USERNAME, dataSource.determinePassword());
    }

    /** Package-private for the tests, which make logins of their own; {@code username} must be a plain identifier. */
    SampleReaderLogin(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate, String username,
                      String databasePassword) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.username = username;
        this.password = derivedFrom(databasePassword);
    }

    String username() {
        return username;
    }

    String password() {
        return password;
    }

    /**
     * Creates the login if it is missing, and sets its password and its rights again. A change made at the same time
     * from another database of the server fails one of the two, so it is tried again; a lasting failure stops startup.
     */
    @PostConstruct
    void prepare() {
        for (int attempt = 1; ; attempt++) {
            try {
                prepareOnce();
                return;
            } catch (DataAccessException e) {
                if (attempt == ATTEMPTS) {
                    throw e;
                }
                log.info("Preparing the database tool's login failed and is tried again: {}", e.getMessage());
                pause(attempt * PAUSE_MILLIS);
            }
        }
    }

    private void prepareOnce() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(" + LOCK + ")");
            Boolean exists = jdbcTemplate.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = ?)", Boolean.class, username);
            if (!Boolean.TRUE.equals(exists)) {
                jdbcTemplate.execute("CREATE ROLE " + username);
            }
            jdbcTemplate.execute("ALTER ROLE " + username
                    + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS");
            jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
                // The driver sends the password already hashed, so it is never in a server log.
                connection.unwrap(PGConnection.class).alterUserPassword(username, password.toCharArray(), null);
                return null;
            });
            jdbcTemplate.execute("REVOKE ALL ON ALL TABLES IN SCHEMA public FROM " + username);
            jdbcTemplate.execute("GRANT SELECT ON " + String.join(", ", TABLES) + " TO " + username);
            hideItsQueries();
            closeWhatEveryLoginMayUse();
        });
    }

    /** Every call of the tool uses this login, and a login may see its own queries: one chat's would show in another. */
    private void hideItsQueries() {
        // Settings only a superuser may change, so a query cannot turn them on again.
        jdbcTemplate.execute("ALTER ROLE " + username + " SET track_activities = off");
        jdbcTemplate.execute("ALTER ROLE " + username + " SET pg_stat_statements.track = 'none'");
    }

    /** Taken from PUBLIC, because a right every login has cannot be taken from one. Superusers keep everything. */
    private void closeWhatEveryLoginMayUse() {
        // Its functions search the keyword index of the documents' sections without asking for the right to read them.
        jdbcTemplate.execute("REVOKE USAGE ON SCHEMA paradedb FROM PUBLIC");
        // A login may end its own sessions, which here are other chats' queries.
        jdbcTemplate.execute("REVOKE EXECUTE ON FUNCTION pg_terminate_backend(integer, bigint), "
                + "pg_cancel_backend(integer) FROM PUBLIC");
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while preparing the database tool's login", e);
        }
    }

    /** The same in every backend on one database, so starting a second one does not lock out the first one's tool. */
    private static String derivedFrom(String databasePassword) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(databasePassword.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(USERNAME.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
