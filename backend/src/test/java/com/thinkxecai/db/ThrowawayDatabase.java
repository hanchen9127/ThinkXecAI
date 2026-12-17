package com.thinkxecai.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** A database a test creates and drops again, on the server of the shared test database. */
public final class ThrowawayDatabase {

    private static final String PREFIX = "thinkxecai_migration_";

    /** A throwaway database this old was left by a killed run; a younger one may belong to a run still going. */
    private static final Duration LEFTOVER_AGE = Duration.ofHours(1);

    private final JdbcTemplate server;
    private final String name;
    private final String url;

    private ThrowawayDatabase(JdbcTemplate server, String name, String url) {
        this.server = server;
        this.name = name;
        this.url = url;
    }

    /** Creates an empty database, after dropping those that killed runs left behind. */
    public static ThrowawayDatabase create(String applicationUrl, String username, String password) {
        JdbcTemplate server = new JdbcTemplate(new DriverManagerDataSource(applicationUrl, username, password));
        dropLeftovers(server);
        // 21 + 13 + 1 + 16 = 51 characters, within PostgreSQL's 63, so the name is never truncated.
        String name = PREFIX + Instant.now().toEpochMilli() + "_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        server.execute("CREATE DATABASE " + quoted(name));
        int slash = applicationUrl.lastIndexOf('/');
        int query = applicationUrl.indexOf('?', slash);
        return new ThrowawayDatabase(server, name,
                applicationUrl.substring(0, slash + 1) + name + (query < 0 ? "" : applicationUrl.substring(query)));
    }

    public String url() {
        return url;
    }

    public void drop() {
        drop(server, name);
    }

    /** Whether {@code jdbcTemplate} works on a throwaway database, where a test may clear what it did not write. */
    public static boolean isUsedBy(JdbcTemplate jdbcTemplate) {
        String current = jdbcTemplate.queryForObject("SELECT current_database()", String.class);
        return current != null && current.startsWith(PREFIX);
    }

    /** The creation time is read from the name, so a run going on at the same time keeps its own. */
    private static void dropLeftovers(JdbcTemplate server) {
        long cutoff = Instant.now().minus(LEFTOVER_AGE).toEpochMilli();
        server.queryForList("SELECT datname FROM pg_database WHERE datname LIKE ?",
                        // "_" matches any character in LIKE; escaped, only this exact prefix matches.
                        String.class, PREFIX.replace("_", "\\_") + "%")
                .stream()
                .filter(name -> createdMillis(name) < cutoff)
                .forEach(name -> drop(server, name));
    }

    private static void drop(JdbcTemplate server, String name) {
        server.execute("DROP DATABASE IF EXISTS " + quoted(name) + " WITH (FORCE)");
    }

    /** A database name as a quoted SQL identifier, so no name can end the statement early. */
    private static String quoted(String name) {
        return '"' + name.replace("\"", "\"\"") + '"';
    }

    /** The creation time in a throwaway database's name, or 0 for a name from before it carried one. */
    private static long createdMillis(String databaseName) {
        String rest = databaseName.substring(PREFIX.length());
        int underscore = rest.indexOf('_');
        try {
            return underscore < 0 ? 0 : Long.parseLong(rest.substring(0, underscore));
        } catch (NumberFormatException noTime) {
            return 0;
        }
    }
}
