-- Cafe Insight 전체 데이터베이스 준비 SQL
-- 새 DB 또는 기존 DB에서 한 번 실행할 수 있습니다.
-- 로그인 계정은 APP_ACCOUNTS에 해시로 저장합니다. USERS의 기존 관리자 행은 매장 소유 관계용입니다.

CREATE DATABASE IF NOT EXISTS cafe_admin_db
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE cafe_admin_db;

-- 1. 관리자 계정
CREATE TABLE IF NOT EXISTS USERS (
    user_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    user_name VARCHAR(100) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

-- 2. 공통코드: 화면에 표시할 이름과 DB에 저장할 코드를 한 곳에서 관리합니다.
CREATE TABLE IF NOT EXISTS COMMON_CODE_GROUPS (
    group_code VARCHAR(50) PRIMARY KEY,
    group_name VARCHAR(100) NOT NULL,
    description VARCHAR(255) NOT NULL DEFAULT '',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS COMMON_CODES (
    code VARCHAR(50) PRIMARY KEY,
    group_code VARCHAR(50) NOT NULL,
    code_name VARCHAR(100) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    value1 VARCHAR(255) NULL,
    value2 VARCHAR(255) NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (group_code) REFERENCES COMMON_CODE_GROUPS(group_code),
    UNIQUE (group_code, code_name),
    INDEX idx_common_codes_group_order (group_code, sort_order)
);

INSERT INTO COMMON_CODE_GROUPS (group_code, group_name, description) VALUES
    ('TIME_SLOT', '매출 시간대', '주문 및 시간대별 매출 구간'),
    ('STORE_STATUS', '매장 상태', '매장 운영 및 삭제 상태'),
    ('AREA_TYPE', '상권 유형', '매장이 속한 상권 분류'),
    ('MENU_CATEGORY', '메뉴 분류', '카페 메뉴의 음료·디저트 구분')
ON DUPLICATE KEY UPDATE
    group_name = VALUES(group_name), description = VALUES(description), is_active = TRUE;

INSERT INTO COMMON_CODES (code, group_code, code_name, sort_order, value1, value2) VALUES
    ('T01', 'TIME_SLOT', '00~06시', 1, '0', '6'),
    ('T02', 'TIME_SLOT', '06~11시', 2, '6', '11'),
    ('T03', 'TIME_SLOT', '11~14시', 3, '11', '14'),
    ('T04', 'TIME_SLOT', '14~17시', 4, '14', '17'),
    ('T05', 'TIME_SLOT', '17~21시', 5, '17', '21'),
    ('T06', 'TIME_SLOT', '21~24시', 6, '21', '24'),
    ('OPERATING', 'STORE_STATUS', '운영 중', 1, NULL, NULL),
    ('DELETED', 'STORE_STATUS', '삭제됨', 2, NULL, NULL),
    ('ALLEY', 'AREA_TYPE', '골목상권', 1, NULL, NULL),
    ('TRADITIONAL_MARKET', 'AREA_TYPE', '전통시장', 2, NULL, NULL),
    ('DEVELOPED', 'AREA_TYPE', '발달상권', 3, NULL, NULL),
    ('BEVERAGE', 'MENU_CATEGORY', '음료', 1, NULL, NULL),
    ('DESSERT', 'MENU_CATEGORY', '디저트', 2, NULL, NULL)
ON DUPLICATE KEY UPDATE
    group_code = VALUES(group_code), code_name = VALUES(code_name),
    sort_order = VALUES(sort_order), value1 = VALUES(value1), value2 = VALUES(value2), is_active = TRUE;

-- 카페에서 판매하는 메뉴와 현재 가격입니다.
CREATE TABLE IF NOT EXISTS CAFE_MENUS (
    menu_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    menu_code VARCHAR(30) NOT NULL UNIQUE,
    menu_name VARCHAR(100) NOT NULL UNIQUE,
    category_code VARCHAR(50) NOT NULL,
    price DECIMAL(10,2) NOT NULL,
    display_order INT NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_cafe_menus_category_code
        FOREIGN KEY (category_code) REFERENCES COMMON_CODES(code),
    CONSTRAINT chk_cafe_menus_price CHECK (price >= 0),
    INDEX idx_cafe_menus_category_order (category_code, display_order)
);

INSERT INTO CAFE_MENUS
    (menu_code, menu_name, category_code, price, display_order, is_active)
VALUES
    ('CM001', '아메리카노', 'BEVERAGE', 5000, 1, TRUE),
    ('CM002', '카페라떼', 'BEVERAGE', 6000, 2, TRUE),
    ('CM003', '카라멜 마키야토', 'BEVERAGE', 7000, 3, TRUE),
    ('CM004', '쿠키', 'DESSERT', 4000, 4, TRUE),
    ('CM005', '케익', 'DESSERT', 7000, 5, TRUE)
ON DUPLICATE KEY UPDATE
    menu_name = VALUES(menu_name), category_code = VALUES(category_code),
    price = VALUES(price), display_order = VALUES(display_order), is_active = VALUES(is_active);

-- 3. 상권/지역
CREATE TABLE IF NOT EXISTS COMMERCIAL_AREAS (
    area_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    area_name VARCHAR(100) NOT NULL,
    area_code VARCHAR(50) NOT NULL UNIQUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

-- 4. 매장
CREATE TABLE IF NOT EXISTS STORES (
    store_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    area_id BIGINT NOT NULL,
    store_name VARCHAR(100) NOT NULL,
    store_address VARCHAR(255) NOT NULL DEFAULT '',
    area_type VARCHAR(50) NOT NULL DEFAULT 'ALLEY',
    brand_name VARCHAR(100) NOT NULL,
    base_daily_sales DECIMAL(15,2) NOT NULL DEFAULT 0,
    manager_name VARCHAR(100) NOT NULL DEFAULT '',
    opening_hours VARCHAR(100) NOT NULL DEFAULT '07:00 ~ 23:00',
    status VARCHAR(50) NOT NULL DEFAULT 'OPERATING',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES USERS(user_id),
    FOREIGN KEY (area_id) REFERENCES COMMERCIAL_AREAS(area_id),
    CONSTRAINT fk_stores_area_type_code FOREIGN KEY (area_type) REFERENCES COMMON_CODES(code),
    CONSTRAINT fk_stores_status_code FOREIGN KEY (status) REFERENCES COMMON_CODES(code)
);

-- 이미 STORES 표가 만들어져 있으면, 빠진 매장 관리용 칸만 추가합니다.
DROP PROCEDURE IF EXISTS ensure_store_column;
DELIMITER $$
CREATE PROCEDURE ensure_store_column(IN column_name_to_add VARCHAR(64), IN column_definition TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'STORES'
          AND column_name = column_name_to_add
    ) THEN
        SET @add_column_sql = CONCAT(
            'ALTER TABLE STORES ADD COLUMN `', column_name_to_add, '` ', column_definition
        );
        PREPARE add_column_statement FROM @add_column_sql;
        EXECUTE add_column_statement;
        DEALLOCATE PREPARE add_column_statement;
    END IF;
END$$
DELIMITER ;

CALL ensure_store_column('store_address', 'VARCHAR(255) NOT NULL DEFAULT ''''');
CALL ensure_store_column('area_type', 'VARCHAR(50) NOT NULL DEFAULT ''ALLEY''');
CALL ensure_store_column('manager_name', 'VARCHAR(100) NOT NULL DEFAULT ''''');
CALL ensure_store_column('opening_hours', 'VARCHAR(100) NOT NULL DEFAULT ''07:00 ~ 23:00''');
CALL ensure_store_column('status', 'VARCHAR(50) NOT NULL DEFAULT ''OPERATING''');
DROP PROCEDURE ensure_store_column;

-- 5. 날짜별 매출
CREATE TABLE IF NOT EXISTS SALES (
    sale_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    sale_date DATE NOT NULL,
    total_sales DECIMAL(15,2) NOT NULL,
    order_count INT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (store_id) REFERENCES STORES(store_id),
    UNIQUE (store_id, sale_date)
);

-- 6. 시간대별 매출
CREATE TABLE IF NOT EXISTS SALES_HOURLY (
    hourly_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    sale_id BIGINT NOT NULL,
    time_slot VARCHAR(50) NOT NULL,
    sales_amount DECIMAL(15,2) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (sale_id) REFERENCES SALES(sale_id) ON DELETE CASCADE,
    CONSTRAINT fk_sales_hourly_time_slot_code FOREIGN KEY (time_slot) REFERENCES COMMON_CODES(code),
    UNIQUE (sale_id, time_slot)
);

-- 주문별 시연 내역을 저장합니다. 스케줄러가 한 건씩 추가합니다.
CREATE TABLE IF NOT EXISTS SALES_ORDERS (
    order_id VARCHAR(80) PRIMARY KEY,
    store_id BIGINT NOT NULL,
    ordered_at DATETIME NOT NULL,
    time_slot VARCHAR(50) NOT NULL,
    items_json JSON NOT NULL,
    total_quantity INT NOT NULL,
    total_amount DECIMAL(15,2) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (store_id) REFERENCES STORES(store_id),
    CONSTRAINT fk_sales_orders_time_slot_code FOREIGN KEY (time_slot) REFERENCES COMMON_CODES(code),
    INDEX idx_sales_orders_store_time (store_id, ordered_at)
);

-- 완료된 한 시간 매출을 직전 한 시간과 비교한 알림입니다.
CREATE TABLE IF NOT EXISTS NOTIFICATIONS (
    notification_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    period_start DATETIME NOT NULL,
    period_end DATETIME NOT NULL,
    previous_sales DECIMAL(15,2) NOT NULL,
    current_sales DECIMAL(15,2) NOT NULL,
    change_percent DECIMAL(8,2) NOT NULL,
    direction VARCHAR(10) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at DATETIME NULL,
    CONSTRAINT fk_notifications_store FOREIGN KEY (store_id) REFERENCES STORES(store_id),
    UNIQUE KEY uq_notifications_store_period (store_id, period_end),
    INDEX idx_notifications_recent (period_end, notification_id)
);

-- 상권 전체 업종의 분기 평균(매장 자체 매출과는 별도)입니다.
CREATE TABLE IF NOT EXISTS COMMERCIAL_AREA_SALES_AVERAGES (
    benchmark_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    area_id BIGINT NOT NULL,
    base_year INT NOT NULL,
    industry_name VARCHAR(100) NOT NULL,
    average_quarterly_sales DECIMAL(15,2) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (area_id) REFERENCES COMMERCIAL_AREAS(area_id),
    UNIQUE (area_id, base_year, industry_name)
);

-- 6. AI 분석 결과
CREATE TABLE IF NOT EXISTS DAILY_AI_SALES_QUESTIONS (
    question_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    analysis_date DATE NOT NULL,
    store_key VARCHAR(50) NOT NULL,
    question_number INT NOT NULL,
    question TEXT NOT NULL,
    answer LONGTEXT NOT NULL,
    model VARCHAR(100) NOT NULL,
    asked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_daily_ai_question_number (analysis_date, store_key, question_number),
    INDEX idx_daily_ai_question_recent (analysis_date, store_key, question_id)
);

CREATE TABLE IF NOT EXISTS DAILY_AI_SALES_ANALYSES (
    analysis_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    analysis_date DATE NOT NULL,
    store_key VARCHAR(50) NOT NULL,
    answer LONGTEXT NOT NULL,
    model VARCHAR(100) NOT NULL,
    analyzed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_daily_ai_sales_date_store (analysis_date, store_key)
);

CREATE TABLE IF NOT EXISTS AI_ANALYSES (
    analysis_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    analysis_summary TEXT,
    recommendations JSON,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (store_id) REFERENCES STORES(store_id)
);

-- 7. AI 질문과 답변 기록
CREATE TABLE IF NOT EXISTS AI_CHAT_HISTORY (
    chat_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    store_id BIGINT NULL,
    question TEXT NOT NULL,
    answer LONGTEXT NOT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES USERS(user_id),
    FOREIGN KEY (store_id) REFERENCES STORES(store_id) ON DELETE SET NULL
);

-- 기존 한글 값을 공통코드로 변환하고 공통코드 외래 키를 보장합니다.
UPDATE STORES SET area_type = CASE area_type
    WHEN '골목상권' THEN 'ALLEY' WHEN '전통시장' THEN 'TRADITIONAL_MARKET'
    WHEN '발달상권' THEN 'DEVELOPED' ELSE area_type END;
UPDATE STORES SET status = CASE status
    WHEN '운영 중' THEN 'OPERATING' WHEN '삭제됨' THEN 'DELETED' ELSE status END;
ALTER TABLE STORES
    MODIFY area_type VARCHAR(50) NOT NULL DEFAULT 'ALLEY',
    MODIFY status VARCHAR(50) NOT NULL DEFAULT 'OPERATING';
ALTER TABLE SALES_HOURLY MODIFY time_slot VARCHAR(50) NOT NULL;
ALTER TABLE SALES_ORDERS MODIFY time_slot VARCHAR(50) NOT NULL;

DROP PROCEDURE IF EXISTS add_common_code_fk;
DELIMITER $$
CREATE PROCEDURE add_common_code_fk(
    IN constraint_to_add VARCHAR(64), IN table_to_change VARCHAR(64), IN column_to_link VARCHAR(64)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.table_constraints
        WHERE constraint_schema = DATABASE() AND constraint_name = constraint_to_add
          AND constraint_type = 'FOREIGN KEY'
    ) THEN
        SET @fk_sql = CONCAT('ALTER TABLE `', table_to_change, '` ADD CONSTRAINT `',
            constraint_to_add, '` FOREIGN KEY (`', column_to_link, '`) REFERENCES COMMON_CODES(code)');
        PREPARE fk_statement FROM @fk_sql;
        EXECUTE fk_statement;
        DEALLOCATE PREPARE fk_statement;
    END IF;
END$$
DELIMITER ;
CALL add_common_code_fk('fk_stores_area_type_code', 'STORES', 'area_type');
CALL add_common_code_fk('fk_stores_status_code', 'STORES', 'status');
CALL add_common_code_fk('fk_sales_hourly_time_slot_code', 'SALES_HOURLY', 'time_slot');
CALL add_common_code_fk('fk_sales_orders_time_slot_code', 'SALES_ORDERS', 'time_slot');
DROP PROCEDURE add_common_code_fk;

-- 기존 데이터는 유지하고, 없는 등록일/수정일 열만 추가합니다.
-- 기존 created_at 값은 보존합니다. 기록이 없던 날짜는 실행 시각으로 초기화됩니다.
-- updated_at은 다른 열의 값이 실제 변경될 때 자동 갱신됩니다.
USE cafe_admin_db;

DROP PROCEDURE IF EXISTS cafe_ensure_audit_columns;
DELIMITER $$
CREATE PROCEDURE cafe_ensure_audit_columns(IN target_table VARCHAR(64))
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND LOWER(table_name) = LOWER(target_table)
          AND column_name = 'created_at'
    ) THEN
        SET @audit_sql = CONCAT('ALTER TABLE `', target_table,
            '` ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP');
        PREPARE audit_statement FROM @audit_sql;
        EXECUTE audit_statement;
        DEALLOCATE PREPARE audit_statement;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND LOWER(table_name) = LOWER(target_table)
          AND column_name = 'updated_at'
    ) THEN
        SET @audit_sql = CONCAT('ALTER TABLE `', target_table,
            '` ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP');
        PREPARE audit_statement FROM @audit_sql;
        EXECUTE audit_statement;
        DEALLOCATE PREPARE audit_statement;
    END IF;
END$$
DELIMITER ;

CALL cafe_ensure_audit_columns('USERS');
CALL cafe_ensure_audit_columns('COMMON_CODE_GROUPS');
CALL cafe_ensure_audit_columns('COMMON_CODES');
CALL cafe_ensure_audit_columns('CAFE_MENUS');
CALL cafe_ensure_audit_columns('COMMERCIAL_AREAS');
CALL cafe_ensure_audit_columns('STORES');
CALL cafe_ensure_audit_columns('SALES');
CALL cafe_ensure_audit_columns('SALES_HOURLY');
CALL cafe_ensure_audit_columns('SALES_ORDERS');
CALL cafe_ensure_audit_columns('COMMERCIAL_AREA_SALES_AVERAGES');
CALL cafe_ensure_audit_columns('AI_ANALYSES');
CALL cafe_ensure_audit_columns('AI_CHAT_HISTORY');
DROP PROCEDURE cafe_ensure_audit_columns;

-- 8. 기존 매장 소유 관계에 필요한 USERS 행이 없으면 추가합니다.
-- 이 행의 password_hash 문구는 로그인 인증에 사용하지 않습니다.
INSERT INTO USERS (email, password_hash, user_name)
VALUES ('manager@cafeinsight.kr', 'DEMO_LOGIN_NOT_CONNECTED', '매장 관리자')
ON DUPLICATE KEY UPDATE user_name = '매장 관리자';

SET @admin_user_id = (
    SELECT user_id FROM USERS WHERE email = 'manager@cafeinsight.kr' LIMIT 1
);

-- 9. 세 매장의 실제 상권 이름을 등록합니다.
INSERT INTO COMMERCIAL_AREAS (area_name, area_code) VALUES
    ('독립문역 1번', 'SEOUL-ALLEY-INDEPENDENCE-01'),
    ('망원시장', 'SEOUL-TRADITIONAL-MANGWON'),
    ('강남역', 'SEOUL-DEVELOPED-GANGNAM')
ON DUPLICATE KEY UPDATE area_name = VALUES(area_name);

-- 기존 매장명을 새 이름으로 바꿉니다.
UPDATE STORES
SET store_name = '독립문역 1호점'
WHERE store_name = '독립문역 1번점';

-- 기존 시연 매장이 아직 없는 경우에만 등록합니다.
INSERT INTO STORES
    (user_id, area_id, store_name, store_address, area_type, brand_name,
     base_daily_sales, manager_name, opening_hours, status)
SELECT @admin_user_id, area.area_id, sample.store_name, sample.store_address,
       sample.area_type, 'Cafe Insight', 0, sample.manager_name,
       sample.opening_hours, 'OPERATING'
FROM (
    SELECT '독립문역 1호점' AS store_name,
           '서울특별시 종로구 통일로 247' AS store_address,
           'ALLEY' AS area_type, '김민수' AS manager_name,
           '07:00 ~ 23:00' AS opening_hours,
           'SEOUL-ALLEY-INDEPENDENCE-01' AS area_code
    UNION ALL
    SELECT '망원시장점', '서울특별시 마포구 월드컵로 74', 'TRADITIONAL_MARKET',
           '이지현', '07:00 ~ 23:00', 'SEOUL-TRADITIONAL-MANGWON'
    UNION ALL
    SELECT '강남역점', '서울특별시 강남구 강남대로 지하 396', 'DEVELOPED',
           '박서준', '07:00 ~ 23:00', 'SEOUL-DEVELOPED-GANGNAM'
) AS sample
JOIN COMMERCIAL_AREAS area ON area.area_code = sample.area_code
WHERE @admin_user_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM STORES existing
      WHERE existing.store_name = sample.store_name
        AND existing.user_id = @admin_user_id
  );

UPDATE STORES SET opening_hours = '07:00 ~ 23:00';

-- CSV에서 계산한 2025년 커피·음료 업종의 상권별 분기 평균을 DB에 넣습니다.
INSERT INTO COMMERCIAL_AREA_SALES_AVERAGES
    (area_id, base_year, industry_name, average_quarterly_sales)
SELECT a.area_id, 2025, '커피-음료', seed.average_quarterly_sales
FROM (
    SELECT 'SEOUL-ALLEY-INDEPENDENCE-01' AS area_code, 58179147.25 AS average_quarterly_sales
    UNION ALL SELECT 'SEOUL-TRADITIONAL-MANGWON', 69777773.00
    UNION ALL SELECT 'SEOUL-DEVELOPED-GANGNAM', 13758259464.75
) AS seed
JOIN COMMERCIAL_AREAS a ON a.area_code = seed.area_code
ON DUPLICATE KEY UPDATE average_quarterly_sales = VALUES(average_quarterly_sales);

-- 실행 결과 확인: 이 숫자를 backend/.env의 CAFE_ADMIN_USER_ID에 적습니다.
SELECT user_id, email, user_name
FROM USERS
WHERE email = 'manager@cafeinsight.kr';

SELECT store_id, store_name, area_type, status
FROM STORES
WHERE user_id = @admin_user_id
ORDER BY store_id;

SELECT menu_id, menu_code, menu_name, category_code, price, is_active
FROM CAFE_MENUS
ORDER BY display_order;

-- 관리자·매장 직원 로그인 및 대화. 기존 매장과 매출 데이터는 유지합니다.
-- 백엔드가 첫 로그인/메시지 요청 때 같은 표와 계정을 자동 준비하므로 별도 실행은 선택입니다.

CREATE TABLE IF NOT EXISTS APP_ACCOUNTS (
    email VARCHAR(255) PRIMARY KEY,
    password_hash VARCHAR(255) NOT NULL,
    account_role VARCHAR(20) NOT NULL,
    store_id BIGINT NULL,
    display_name VARCHAR(100) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (store_id) REFERENCES STORES(store_id)
);

CREATE TABLE IF NOT EXISTS APP_SESSIONS (
    token_hash CHAR(64) PRIMARY KEY,
    email VARCHAR(255) NOT NULL,
    expires_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_app_sessions_expiry (expires_at),
    FOREIGN KEY (email) REFERENCES APP_ACCOUNTS(email) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS STORE_MESSAGES (
    message_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    sender_email VARCHAR(255) NOT NULL,
    sender_role VARCHAR(20) NOT NULL,
    message_kind VARCHAR(20) NOT NULL DEFAULT 'CHAT',
    body TEXT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at DATETIME NULL,
    INDEX idx_store_messages_recent (store_id, message_id),
    FOREIGN KEY (store_id) REFERENCES STORES(store_id)
);

INSERT IGNORE INTO APP_ACCOUNTS (email, password_hash, account_role, store_id, display_name)
VALUES ('admin@cafeinsight.kr', 'pbkdf2$120000$7f3151cf9fea8dec9f0d34784aed5816$ddbc93018cf08063d592379e3a8324be24b89749886fd0988abbec84921734e0', 'ADMIN', NULL, '매장 관리자');

INSERT IGNORE INTO APP_ACCOUNTS (email, password_hash, account_role, store_id, display_name)
SELECT 'test1@cafeinsight.kr', 'pbkdf2$120000$4890fba5cf1604fd2fe8109487a21eb3$242a09a3969ff3aa6997a49a6721f15203276df10869e2046af69f0d37c03fbf', 'STAFF', s.store_id, '독립문역 1호점 직원'
FROM STORES s JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
WHERE a.area_code = 'SEOUL-ALLEY-INDEPENDENCE-01' AND s.status <> 'DELETED'
ORDER BY s.store_id LIMIT 1;

INSERT IGNORE INTO APP_ACCOUNTS (email, password_hash, account_role, store_id, display_name)
SELECT 'test2@cafeinsight.kr', 'pbkdf2$120000$9c9e5487d38d1806cfbc41b06a7d2ec1$6ca2adbce8f6e7a4ba0389aba4bbeac5bcc5e74b55b38b6a3abb74fafcfedd47', 'STAFF', s.store_id, '망원시장점 직원'
FROM STORES s JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
WHERE a.area_code = 'SEOUL-TRADITIONAL-MANGWON' AND s.status <> 'DELETED'
ORDER BY s.store_id LIMIT 1;

INSERT IGNORE INTO APP_ACCOUNTS (email, password_hash, account_role, store_id, display_name)
SELECT 'test3@cafeinsight.kr', 'pbkdf2$120000$cef811f6b62971ad4b25ef8961f0f1a6$bd5ec56e89aaf4c9840b19df894fce3e5c50d18cb7551fd16d33dd9f5321a115', 'STAFF', s.store_id, '강남역점 직원'
FROM STORES s JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
WHERE a.area_code = 'SEOUL-DEVELOPED-GANGNAM' AND s.status <> 'DELETED'
ORDER BY s.store_id LIMIT 1;
