USE cafe_admin_db;

-- 주문 더미를 한 번에 합산해 넣는 방식은 실시간 주문 시연에 사용하지 않습니다.
-- 백엔드를 실행하면 DemoOrderScheduler가 주문을 5초마다 SALES_ORDERS에 저장하고,
-- SALES와 SALES_HOURLY를 함께 갱신합니다.
-- 현재 저장된 주문 수 확인:
SELECT COUNT(*) AS saved_demo_orders FROM SALES_ORDERS;
