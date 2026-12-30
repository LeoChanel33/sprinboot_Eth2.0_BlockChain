-- MySQL 8.4; select the eth20 database before applying this schema once.
-- All table and column names use lowercase snake_case.
-- Each requested identifier has its own unique constraint, not a composite unique index.
CREATE TABLE client_child_enterprise (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    account_hash_key VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    child_enterprise_name VARCHAR(255) NOT NULL,
    child_enterprise_hash_key VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    create_date TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uq_client_child_enterprise_account_hash_key UNIQUE (account_hash_key),
    CONSTRAINT uq_client_child_enterprise_name UNIQUE (child_enterprise_name),
    CONSTRAINT uq_client_child_enterprise_hash_key UNIQUE (child_enterprise_hash_key)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
