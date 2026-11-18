-- TiDB에서 새 한 시간 매출 알림 표만 준비합니다.
-- 이미 표가 있으면 기존 알림은 그대로 둡니다.
USE cafe_admin_db;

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

-- 표가 만들어졌는지 확인합니다. 첫 실행 전에는 0건이어도 정상입니다.
SELECT COUNT(*) AS notification_count FROM NOTIFICATIONS;
