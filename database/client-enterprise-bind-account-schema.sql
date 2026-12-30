-- MySQL 8.4; select the eth20 database before applying this schema once.
-- Table and column names use lowercase snake_case.
CREATE TABLE client_enterprise_bind_account (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    client_enterprise_hash_key VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    client_bind_account VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    create_date TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_date TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uq_client_enterprise_bind_account_hash_key UNIQUE (client_enterprise_hash_key)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
