-- Existing MySQL 8.4 eth20.eth_client. Apply once, after checking for duplicates.
-- Case-insensitive, accent-sensitive Mail uniqueness. No rows are removed or overwritten.
-- Preflight (must return zero rows):
-- SELECT LOWER(TRIM(mail)) COLLATE utf8mb4_0900_as_ci, COUNT(*) FROM eth_client
-- WHERE mail IS NOT NULL GROUP BY LOWER(TRIM(mail)) COLLATE utf8mb4_0900_as_ci HAVING COUNT(*) > 1;
ALTER TABLE eth_client
    MODIFY COLUMN mail VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NULL,
    ADD CONSTRAINT uq_eth_client_mail UNIQUE (mail);
