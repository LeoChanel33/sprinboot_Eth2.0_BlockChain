-- MySQL 8.4; target database: eth20. Enterprise names and numbers are independently unique.
-- Apply once to an existing database; use a lowercase table name consistently.
CREATE TABLE enterprises (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    enterprises_name VARCHAR(255) NOT NULL COMMENT 'Enterprise name',
    enterprises_business_number CHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '8-digit business number',
    business_address VARCHAR(500) NOT NULL,
    business_phone VARCHAR(32) NOT NULL,
    business_mail VARCHAR(254) NOT NULL,
    create_date TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT 'Creation time; stored in UTC, displayed in the session time zone',
    create_admin VARCHAR(255) NOT NULL COMMENT 'Creating administrator account or system_seed for fixtures',
    PRIMARY KEY (id),
    CONSTRAINT uq_enterprises_name UNIQUE (enterprises_name),
    CONSTRAINT uq_enterprises_business_number UNIQUE (enterprises_business_number),
    CONSTRAINT chk_enterprises_business_number CHECK (enterprises_business_number REGEXP '^[0-9]{8}$')
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
