package com.thinkxecai.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The database the backend runs on offers keyword search next to vector search (ADR 084, spec
 * database-migrations): pgvector 0.8 or later, and {@code pg_search} preloaded so it can be installed in
 * any database. A wrong image or a missing preload fails here, not in a later keyword search.
 */
@SpringBootTest
class DatabaseExtensionsTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void theServerIsPostgres18() {
        Integer major = jdbcTemplate.queryForObject(
                "SELECT current_setting('server_version_num')::int / 10000", Integer.class);

        assertThat(major).isEqualTo(18);
    }

    @Test
    void pgvectorIsAvailableAtVersion08OrLater() {
        String version = availableVersion("vector");

        assertThat(version).as("pgvector must be available").isNotNull();
        int[] parts = Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
        assertThat(parts[0] > 0 || parts[1] >= 8).as("pgvector %s is older than 0.8", version).isTrue();
    }

    @Test
    void pgSearchIsAvailable() {
        assertThat(availableVersion("pg_search")).as("pg_search must be available").isNotNull();
    }

    @Test
    void pgSearchIsPreloaded() {
        String preload = jdbcTemplate.queryForObject("SHOW shared_preload_libraries", String.class);

        List<String> libraries = Arrays.stream(preload.split(",")).map(String::trim).toList();
        assertThat(libraries).contains("pg_search");
    }

    /**
     * The image would size memory and workers to the machine on a new volume only; Compose turns that off, so a
     * new volume runs with PostgreSQL's defaults like one moved from the earlier image.
     */
    @Test
    void theImageDoesNotTuneTheServer() {
        String source = jdbcTemplate.queryForObject(
                "SELECT source FROM pg_settings WHERE name = 'max_parallel_workers'", String.class);

        assertThat(source).isEqualTo("default");
    }

    /**
     * A new volume also preloads pg_search from the configuration file the image writes, so only the source
     * shows that the Compose command sets it, which a volume from the earlier image depends on.
     */
    @Test
    void thePreloadComesFromTheCommandLine() {
        String source = jdbcTemplate.queryForObject(
                "SELECT source FROM pg_settings WHERE name = 'shared_preload_libraries'", String.class);

        assertThat(source).isEqualTo("command line");
    }

    private String availableVersion(String extension) {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT default_version FROM pg_available_extensions WHERE name = ?", String.class, extension);
        return versions.isEmpty() ? null : versions.get(0);
    }
}
