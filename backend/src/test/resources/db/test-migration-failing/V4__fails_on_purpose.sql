-- Test only (SchemaMigrationTest): a migration that fails, to check that startup stops and nothing is recorded.
CREATE TABLE migration_probe (id INT);
SELECT 1 / 0;
