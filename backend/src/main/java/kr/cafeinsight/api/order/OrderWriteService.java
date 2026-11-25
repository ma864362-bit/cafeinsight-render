package kr.cafeinsight.api.order;

import java.sql.Date;
import java.time.LocalDateTime;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Model: atomically saves an order and both sales summaries. */
@Service
public class OrderWriteService {
    private final JdbcTemplate jdbc;

    public OrderWriteService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public boolean save(OrderEvent event) {
        event.validate();
        LocalDateTime orderedAt = event.orderTime();
        try {
            jdbc.update("""
                    INSERT INTO SALES_ORDERS
                      (order_id, store_id, ordered_at, time_slot, items_json, total_quantity, total_amount)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, event.orderId(), event.storeId(), orderedAt, event.timeSlot(),
                    event.itemsJson(), event.totalQuantity(), event.totalAmount());
        } catch (DuplicateKeyException duplicate) {
            Integer existing = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM SALES_ORDERS WHERE order_id = ?", Integer.class, event.orderId());
            if (existing != null && existing > 0) return false;
            throw duplicate;
        }

        Date saleDate = Date.valueOf(orderedAt.toLocalDate());
        jdbc.update("""
                INSERT INTO SALES (store_id, sale_date, total_sales, order_count)
                VALUES (?, ?, ?, 1)
                ON DUPLICATE KEY UPDATE
                    total_sales = total_sales + VALUES(total_sales),
                    order_count = order_count + 1
                """, event.storeId(), saleDate, event.totalAmount());

        Long saleId = jdbc.queryForObject(
                "SELECT sale_id FROM SALES WHERE store_id = ? AND sale_date = ?",
                Long.class, event.storeId(), saleDate);
        jdbc.update("""
                INSERT INTO SALES_HOURLY (sale_id, time_slot, sales_amount)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE sales_amount = sales_amount + VALUES(sales_amount)
                """, saleId, event.timeSlot(), event.totalAmount());
        return true;
    }
}
