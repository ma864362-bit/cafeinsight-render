package kr.cafeinsight.api.staff;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads only the store ID taken from the authenticated employee session. */
@Repository
public class StaffRepository {
    private static final DateTimeFormatter SQL_DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    public record Store(long id, String name, String address, String manager, String hours) {}
    public record Totals(BigDecimal sales, long orders) {}
    public record Daily(LocalDate date, BigDecimal sales, long orders) {}
    public record Hourly(int hour, BigDecimal sales, long orders) {}
    public record Order(String id, LocalDateTime orderedAt, BigDecimal amount, int quantity, Object itemsJson) {}

    private final JdbcTemplate jdbc;

    public StaffRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Store store(long storeId) {
        List<Store> rows = jdbc.query("""
                SELECT store_id, store_name, store_address, manager_name, opening_hours
                FROM STORES WHERE store_id = ? AND status <> 'DELETED'
                """, (rs, row) -> new Store(rs.getLong("store_id"), rs.getString("store_name"),
                rs.getString("store_address"), rs.getString("manager_name"),
                rs.getString("opening_hours")), storeId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Totals today(long storeId, LocalDate date) {
        List<Totals> rows = jdbc.query("""
                SELECT total_sales, order_count FROM SALES WHERE store_id = ? AND sale_date = ?
                """, (rs, row) -> new Totals(rs.getBigDecimal("total_sales"), rs.getLong("order_count")),
                storeId, Date.valueOf(date));
        return rows.isEmpty() ? new Totals(BigDecimal.ZERO, 0) : rows.get(0);
    }

    public List<Daily> daily(long storeId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT sale_date, total_sales, order_count FROM SALES
                WHERE store_id = ? AND sale_date BETWEEN ? AND ? ORDER BY sale_date
                """, (rs, row) -> new Daily(rs.getDate("sale_date").toLocalDate(),
                rs.getBigDecimal("total_sales"), rs.getLong("order_count")),
                storeId, Date.valueOf(from), Date.valueOf(to));
    }

    public List<Hourly> hourly(long storeId, LocalDate date, LocalDateTime now) {
        return jdbc.query("""
                SELECT HOUR(ordered_at) AS sale_hour, SUM(total_amount) AS total_sales,
                       COUNT(*) AS order_count
                FROM SALES_ORDERS
                WHERE store_id = ? AND ordered_at >= ? AND ordered_at <= ?
                GROUP BY HOUR(ordered_at) ORDER BY sale_hour
                """, (rs, row) -> new Hourly(rs.getInt("sale_hour"),
                rs.getBigDecimal("total_sales"), rs.getLong("order_count")),
                storeId, date.atStartOfDay().format(SQL_DATETIME), now.format(SQL_DATETIME));
    }

    public List<Order> recentOrders(long storeId, LocalDate date, LocalDateTime now) {
        return jdbc.query("""
                SELECT order_id, DATE_FORMAT(ordered_at, '%Y-%m-%d %H:%i:%s') AS ordered_at_text,
                       total_amount, total_quantity, items_json
                FROM SALES_ORDERS
                WHERE store_id = ? AND ordered_at >= ? AND ordered_at <= ?
                ORDER BY ordered_at DESC LIMIT 12
                """, (rs, row) -> new Order(rs.getString("order_id"),
                LocalDateTime.parse(rs.getString("ordered_at_text").replace(' ', 'T')),
                rs.getBigDecimal("total_amount"), rs.getInt("total_quantity"),
                rs.getObject("items_json")), storeId, date.atStartOfDay().format(SQL_DATETIME),
                now.format(SQL_DATETIME));
    }
}
