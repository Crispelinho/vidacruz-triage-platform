-- ADR-04 load evidence (docs/audits/20261129/pgvector-load.md, finding F-1).
--
-- A vector(768) value is about 3 KB, above the 2 KB TOAST threshold, so with the type's default storage the embeddings
-- live out of line. The planner costs a sequential scan by heap pages only, rates it cheaper than the HNSW index scan
-- and, at 10,000 fragments, picks a scan that reads the whole TOAST table (p95 3.5 s at 20 concurrent retrievals).
--
-- PLAIN keeps the vector in the heap row. A row (about 3 KB of vector plus metadata; content stays TOAST-able) still
-- fits an 8 KB page, so inserts cannot fail on size. The heap page count, and with it the planner estimate, then reflects
-- the real scan cost and the index is chosen.
ALTER TABLE evidence_fragments ALTER COLUMN embedding SET STORAGE PLAIN;

-- SET STORAGE applies only to values written afterwards. Rewrite the existing rows (the V4/V6 seed and any ingested
-- corpus) through a text round trip, which builds a new datum instead of reusing the TOAST pointer.
UPDATE evidence_fragments SET embedding = CAST(CAST(embedding AS text) AS vector);
