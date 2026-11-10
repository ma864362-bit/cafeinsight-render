-- 최근 30일 그래프용 시연 매출을 만듭니다.
-- 오늘 매출은 실시간 주문이 만들고, 이 파일은 어제부터 29일 전까지만 채웁니다.
-- 2025년 상권 분기 평균은 매장별 규모 차이만 참고하며 실제 금액을 그대로 복사하지 않습니다.
USE cafe_admin_db;

DROP PROCEDURE IF EXISTS cafe_seed_30day_demo_sales;
DELIMITER $$
CREATE PROCEDURE cafe_seed_30day_demo_sales()
BEGIN
    DECLARE finished INT DEFAULT 0;
    DECLARE current_store_id BIGINT;
    DECLARE quarterly_average DECIMAL(15,2);
    DECLARE minimum_average DECIMAL(15,2);
    DECLARE base_daily_sales BIGINT;
    DECLARE days_ago INT;
    DECLARE target_date DATE;
    DECLARE weekday_factor DECIMAL(6,3);
    DECLARE daily_variation DECIMAL(6,3);
    DECLARE daily_sales BIGINT;
    DECLARE daily_orders INT;
    DECLARE new_sale_id BIGINT;
    DECLARE t02_amount DECIMAL(15,2);
    DECLARE t03_amount DECIMAL(15,2);
    DECLARE t04_amount DECIMAL(15,2);
    DECLARE t05_amount DECIMAL(15,2);

    DECLARE store_cursor CURSOR FOR
        SELECT s.store_id, b.average_quarterly_sales
        FROM STORES s
        JOIN COMMERCIAL_AREA_SALES_AVERAGES b ON b.area_id = s.area_id
        WHERE s.status <> 'DELETED'
          AND b.base_year = 2025
          AND b.industry_name = '커피-음료'
        ORDER BY s.store_id;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET finished = 1;

    SELECT MIN(b.average_quarterly_sales)
    INTO minimum_average
    FROM COMMERCIAL_AREA_SALES_AVERAGES b
    JOIN STORES s ON s.area_id = b.area_id
    WHERE s.status <> 'DELETED'
      AND b.base_year = 2025
      AND b.industry_name = '커피-음료'
      AND b.average_quarterly_sales > 0;

    OPEN store_cursor;
    store_loop: LOOP
        FETCH store_cursor INTO current_store_id, quarterly_average;
        IF finished = 1 THEN LEAVE store_loop; END IF;

        SET base_daily_sales = ROUND(
            1100000 + LEAST(550000, LOG10(GREATEST(quarterly_average / minimum_average, 1)) * 230000), -3
        );
        SET days_ago = 29;

        day_loop: WHILE days_ago >= 1 DO
            SET target_date = CURRENT_DATE() - INTERVAL days_ago DAY;
            IF NOT EXISTS (
                SELECT 1 FROM SALES
                WHERE store_id = current_store_id AND sale_date = target_date
            ) THEN
                SET weekday_factor = CASE DAYOFWEEK(target_date)
                    WHEN 2 THEN 0.92
                    WHEN 3 THEN 0.95
                    WHEN 4 THEN 1.00
                    WHEN 5 THEN 1.04
                    WHEN 6 THEN 1.13
                    WHEN 7 THEN 1.18
                    ELSE 1.08
                END;
                SET daily_variation = 0.93
                    + MOD(current_store_id * 31 + DAYOFYEAR(target_date) * 17, 15) / 100;
                SET daily_sales = ROUND(base_daily_sales * weekday_factor * daily_variation, -3);
                SET daily_orders = GREATEST(1, ROUND(daily_sales / 13000));

                INSERT INTO SALES (store_id, sale_date, total_sales, order_count)
                VALUES (current_store_id, target_date, daily_sales, daily_orders);
                SET new_sale_id = LAST_INSERT_ID();

                SET t02_amount = ROUND(daily_sales * 0.15, -3);
                SET t03_amount = ROUND(daily_sales * 0.27, -3);
                SET t04_amount = ROUND(daily_sales * 0.25, -3);
                SET t05_amount = ROUND(daily_sales * 0.25, -3);
                INSERT INTO SALES_HOURLY (sale_id, time_slot, sales_amount) VALUES
                    (new_sale_id, 'T02', t02_amount),
                    (new_sale_id, 'T03', t03_amount),
                    (new_sale_id, 'T04', t04_amount),
                    (new_sale_id, 'T05', t05_amount),
                    (new_sale_id, 'T06', daily_sales - t02_amount - t03_amount - t04_amount - t05_amount);
            END IF;
            SET days_ago = days_ago - 1;
        END WHILE;
    END LOOP;
    CLOSE store_cursor;
END$$
DELIMITER ;

CALL cafe_seed_30day_demo_sales();
DROP PROCEDURE cafe_seed_30day_demo_sales;

SELECT s.store_name, COUNT(sa.sale_id) AS saved_days,
       SUM(sa.order_count) AS estimated_orders,
       SUM(sa.total_sales) AS total_sales
FROM STORES s
JOIN SALES sa ON sa.store_id = s.store_id
WHERE s.status <> 'DELETED'
  AND sa.sale_date BETWEEN CURRENT_DATE() - INTERVAL 29 DAY AND CURRENT_DATE()
GROUP BY s.store_id, s.store_name
ORDER BY s.store_id;
