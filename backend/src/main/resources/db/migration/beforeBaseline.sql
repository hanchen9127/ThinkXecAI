-- Runs before Flyway baselines a non-empty database that has no migration history (ADR 068).
-- Such a database is only accepted as a complete version 1 database, created by v1's db/init scripts,
-- which are V1-V3 here. db/init ran them one after another and could stop partway, so the last
-- object each script creates must exist; otherwise startup fails and no history is written.
DO $$
BEGIN
    IF to_regclass('public.chunk_bge_m3_doc_id_idx') IS NULL THEN
        RAISE EXCEPTION 'Refusing to baseline: the database is not empty but lacks the end of V1 (index chunk_bge_m3_doc_id_idx). Only a complete version 1 database is baselined; use an empty database instead.';
    END IF;
    IF to_regclass('public.t_comment_summary_daily_product_id_idx') IS NULL THEN
        RAISE EXCEPTION 'Refusing to baseline: the database lacks the end of V2 (index t_comment_summary_daily_product_id_idx). Only a complete version 1 database is baselined; use an empty database instead.';
    END IF;
    -- Checked before the row count: a query on a missing table fails with a less helpful message.
    IF to_regclass('public.t_system_kv') IS NULL THEN
        RAISE EXCEPTION 'Refusing to baseline: the database lacks the end of V3 (table t_system_kv). Only a complete version 1 database is baselined; use an empty database instead.';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM public.t_system_kv) THEN
        RAISE EXCEPTION 'Refusing to baseline: the database lacks the end of V3 (rows in t_system_kv). Only a complete version 1 database is baselined; use an empty database instead.';
    END IF;
END $$;
