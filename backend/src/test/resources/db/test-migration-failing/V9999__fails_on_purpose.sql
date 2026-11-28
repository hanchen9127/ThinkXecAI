-- Test only (SchemaMigrationTest): a migration that fails, to check that startup stops and nothing is
-- recorded. Its version is far above any real one, so it never collides with the next real migration.
CREATE TABLE migration_probe (id INT);
SELECT 1 / 0;
