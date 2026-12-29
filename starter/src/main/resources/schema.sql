CREATE TABLE IF NOT EXISTS tb_user_login (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id VARCHAR(32) NOT NULL,
    password VARCHAR(64) NOT NULL,
    deleted TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_user_login_user_id (user_id),
    KEY idx_tb_user_login_deleted (deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS tb_user_info (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    user_name VARCHAR(32) NOT NULL,
    user_gender TINYINT NOT NULL DEFAULT 0,
    user_signature VARCHAR(128) NULL,
    user_profile VARCHAR(512) NULL,
    money DECIMAL(18, 2) NOT NULL DEFAULT 0.00,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_user_info_user_id (user_id),
    CONSTRAINT fk_tb_user_info_user_login
        FOREIGN KEY (user_id) REFERENCES tb_user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS tb_file_basic (
    file_id BIGINT NOT NULL AUTO_INCREMENT,
    file_url VARCHAR(512) NOT NULL,
    file_status TINYINT NOT NULL DEFAULT 0,
    file_size BIGINT UNSIGNED NOT NULL DEFAULT 0,
    file_hash VARCHAR(64) NOT NULL,
    deleted TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (file_id),
    UNIQUE KEY uk_tb_file_basic_file_hash (file_hash),
    KEY idx_tb_file_basic_file_status (file_status),
    KEY idx_tb_file_basic_deleted (deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS tb_file_info (
    info_id BIGINT NOT NULL AUTO_INCREMENT,
    file_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    description VARCHAR(512) NULL,
    file_view BIGINT UNSIGNED NOT NULL DEFAULT 0,
    file_download BIGINT UNSIGNED NOT NULL DEFAULT 0,
    owner_id BIGINT NOT NULL,
    permission TINYINT NOT NULL DEFAULT 0,
    file_price DECIMAL(18, 2) NOT NULL DEFAULT 0.00,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (info_id),
    UNIQUE KEY uk_tb_file_info_file_id (file_id),
    KEY idx_tb_file_info_owner_id (owner_id),
    CONSTRAINT fk_tb_file_info_file_basic
        FOREIGN KEY (file_id) REFERENCES tb_file_basic (file_id),
    CONSTRAINT fk_tb_file_info_owner_login
        FOREIGN KEY (owner_id) REFERENCES tb_user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS tb_post_info (
    post_id BIGINT NOT NULL AUTO_INCREMENT,
    poster_id BIGINT NOT NULL,
    description VARCHAR(512) NULL,
    deleted TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (post_id),
    KEY idx_tb_post_info_poster_id (poster_id),
    KEY idx_tb_post_info_deleted (deleted),
    CONSTRAINT fk_tb_post_info_poster_login
        FOREIGN KEY (poster_id) REFERENCES tb_user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS tb_post_file (
    id BIGINT NOT NULL AUTO_INCREMENT,
    post_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    file_order INT UNSIGNED NOT NULL,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_post_file_post_file (post_id, file_id),
    UNIQUE KEY uk_tb_post_file_post_order (post_id, file_order),
    KEY idx_tb_post_file_file_id (file_id),
    CONSTRAINT fk_tb_post_file_post_info
        FOREIGN KEY (post_id) REFERENCES tb_post_info (post_id),
    CONSTRAINT fk_tb_post_file_file_basic
        FOREIGN KEY (file_id) REFERENCES tb_file_basic (file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
