-- Each knowledge base records the identity of the embeddings its chunks hold (ADR 078): the provider, the model,
-- the model's digest as the embedding service lists it, the vector dimensions, and what was embedded. A search
-- whose current identity differs fails, and an upload never mixes two identities in one knowledge base.
--
-- Nothing is filled in. A knowledge base that already has chunks keeps them, but with no identity recorded it is
-- unknown: its searches fail and uploads into it are refused until its documents are deleted. A knowledge base
-- without chunks takes the current identity at its next upload.
ALTER TABLE knowledge_base
    ADD COLUMN embedding_provider   TEXT,
    ADD COLUMN embedding_model      TEXT,
    ADD COLUMN embedding_digest     TEXT,
    ADD COLUMN embedding_dimensions INTEGER,
    ADD COLUMN embedding_input      TEXT,
    -- An identity is whole or absent: a part on its own would compare as a mismatch nobody can explain.
    ADD CONSTRAINT knowledge_base_embedding_identity_whole CHECK (
        num_nulls(embedding_provider, embedding_model, embedding_digest, embedding_dimensions, embedding_input)
            IN (0, 5));
