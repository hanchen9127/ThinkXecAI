package com.thinkxecai.db;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Gives a test's application a database of its own, for tests that import a benchmark release: only one release's
 * records are held at a time (ADR 092), so in the shared database, which can be a developer's own, the import would be
 * refused beside a real release, and clearing the records would delete the real ones.
 */
public class OwnDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        Environment environment = context.getEnvironment();
        ThrowawayDatabase database = ThrowawayDatabase.create(
                environment.getRequiredProperty("spring.datasource.url"),
                environment.getRequiredProperty("spring.datasource.username"),
                environment.getRequiredProperty("spring.datasource.password"));
        TestPropertyValues.of("spring.datasource.url=" + database.url()).applyTo(context);
        context.addApplicationListener((ApplicationListener<ContextClosedEvent>) closed -> database.drop());
    }

    /** Clears the stored records, and refuses to in any database but a test's own. */
    public static void clearRecords(JdbcTemplate jdbcTemplate) {
        assertThat(ThrowawayDatabase.isUsedBy(jdbcTemplate)).as("the test runs on a database of its own").isTrue();
        jdbcTemplate.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'payment_platform'", String.class)
                .forEach(table -> jdbcTemplate.execute("TRUNCATE payment_platform." + table));
    }
}
