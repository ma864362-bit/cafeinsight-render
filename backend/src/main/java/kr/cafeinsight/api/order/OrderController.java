package kr.cafeinsight.api.order;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Controller: maps HTTP requests to the order use cases. */
@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderQueryService orders;

    public OrderController(OrderQueryService orders) {
        this.orders = orders;
    }

    @PostMapping("/demo-date")
    public Map<String, Object> alignDemoDate() {
        return orders.alignDemoDate();
    }

    @GetMapping
    public Map<String, Object> list() {
        return orders.listToday();
    }
}
