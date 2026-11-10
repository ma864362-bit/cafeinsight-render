USE cafe_admin_db;

-- 실제 USERS.user_id를 지정한 뒤 실행하세요.
SET @admin_user_id = 1;

UPDATE STORES
SET store_name = '독립문역 1호점'
WHERE store_name = '독립문역 1번점';

INSERT INTO COMMERCIAL_AREAS (area_name, area_code) VALUES
    ('독립문역 1번', 'SEOUL-ALLEY-INDEPENDENCE-01'),
    ('망원시장', 'SEOUL-TRADITIONAL-MANGWON'),
    ('강남역', 'SEOUL-DEVELOPED-GANGNAM')
ON DUPLICATE KEY UPDATE area_name = VALUES(area_name);

INSERT INTO STORES
    (user_id, area_id, store_name, store_address, area_type, brand_name,
     base_daily_sales, manager_name, opening_hours, status)
SELECT @admin_user_id, a.area_id, seed.store_name, seed.store_address,
       seed.area_type, 'Cafe Insight', 0, seed.manager_name,
       seed.opening_hours, 'OPERATING'
FROM (
    SELECT '독립문역 1호점' AS store_name, '서울 종로구 무악동 독립문역 1번' AS store_address,
           'ALLEY' AS area_type, '김민수' AS manager_name, '08:00 ~ 22:00' AS opening_hours,
           'SEOUL-ALLEY-INDEPENDENCE-01' AS area_code
    UNION ALL
    SELECT '망원시장점', '서울 마포구 망원1동 망원시장', 'TRADITIONAL_MARKET', '이지현', '07:30 ~ 22:30', 'SEOUL-TRADITIONAL-MANGWON'
    UNION ALL
    SELECT '강남역점', '서울 강남구 역삼1동 강남역', 'DEVELOPED', '박서준', '08:00 ~ 21:00', 'SEOUL-DEVELOPED-GANGNAM'
) AS seed
JOIN COMMERCIAL_AREAS a ON a.area_code = seed.area_code
WHERE @admin_user_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM USERS u WHERE u.user_id = @admin_user_id)
  AND NOT EXISTS (SELECT 1 FROM STORES s WHERE s.store_name = seed.store_name);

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
