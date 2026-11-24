package kr.cafeinsight.api.order;

import java.sql.Date;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Model: contains the SQL used to read the order and daily sales records. */
@Repository
public class OrderRepository {
    private final JdbcTemplate jdbc;

    public OrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> findRecentDemoOrders(Date date) {
        return jdbc.queryForList("""
                SELECT o.order_id, o.store_id, s.store_name,
                       DATE_FORMAT(o.ordered_at, '%Y-%m-%d %H:%i:%s') AS ordered_at, o.time_slot,
                       time_code.code_name AS time_band,
                       o.items_json, o.total_quantity, o.total_amount
                FROM SALES_ORDERS o
                JOIN STORES s ON s.store_id = o.store_id
                JOIN COMMON_CODES time_code
                  ON time_code.group_code = 'TIME_SLOT'
                 AND time_code.code = o.time_slot
                 AND time_code.is_active = 1
                WHERE o.order_id LIKE 'ORD-20261028-ST-%'
                  AND DATE(o.ordered_at) = ?
                ORDER BY o.ordered_at DESC
                LIMIT 20
                """, date);
    }

    public List<Map<String, Object>> findDailyStoreSales(Date date) {
        return jdbc.queryForList("""
                SELECT s.store_id, s.store_name,
                       COALESCE(SUM(sa.total_sales), 0) AS today_sales,
                       COALESCE(SUM(sa.order_count), 0) AS today_order_count
                FROM STORES s
                LEFT JOIN SALES sa ON sa.store_id = s.store_id AND sa.sale_date = ?
                WHERE s.status <> 'DELETED'
                GROUP BY s.store_id, s.store_name
                ORDER BY s.store_id
                """, date);
    }

    public int countDemoOrders(Date date) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM SALES_ORDERS
                WHERE order_id LIKE 'ORD-20261028-ST-%' AND DATE(ordered_at) = ?
                """, Integer.class, date);
        return count == null ? 0 : count;
    }
}
