package kr.cafeinsight.api.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One order produced by the demo scheduler and consumed by the DB writer. */
public record OrderEvent(String orderId, long storeId, String orderedAt,
                         String timeSlot, String itemsJson, int totalQuantity,
                         BigDecimal totalAmount) {
    public void validate() {
        if (orderId == null || orderId.isBlank() || storeId <= 0 || totalAmount == null
                || totalAmount.signum() <= 0 || totalQuantity <= 0 || timeSlot == null
                || timeSlot.isBlank() || itemsJson == null || itemsJson.isBlank()) {
            throw new IllegalArgumentException("주문 이벤트의 필수 정보가 올바르지 않습니다.");
        }
        orderTime();
    }

    public LocalDateTime orderTime() {
        return LocalDateTime.parse(orderedAt);
    }
}
