package kr.cafeinsight.api.order;

import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Controller: maps HTTP requests to the order use cases. */
@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderQueryService orders;
    private final ObjectProvider<KafkaOrderPublisher> publishers;
    private final ObjectProvider<KafkaOrderConsumer> consumers;
    private final boolean kafkaEnabled;
    private final String kafkaTopic;

    public OrderController(OrderQueryService orders,
                           ObjectProvider<KafkaOrderPublisher> publishers,
                           ObjectProvider<KafkaOrderConsumer> consumers,
                           @Value("${app.kafka.enabled:false}") boolean kafkaEnabled,
                           @Value("${app.kafka.order-topic:cafe.orders.v1}") String kafkaTopic) {
        this.orders = orders;
        this.publishers = publishers;
        this.consumers = consumers;
        this.kafkaEnabled = kafkaEnabled;
        this.kafkaTopic = kafkaTopic;
    }

    @PostMapping("/demo-date")
    public Map<String, Object> alignDemoDate() {
        return orders.alignDemoDate();
    }

    @GetMapping
    public Map<String, Object> list() {
        return orders.listToday();
    }

    @GetMapping("/kafka-status")
    public Map<String, Object> kafkaStatus() {
        KafkaOrderPublisher publisher = publishers.getIfAvailable();
        KafkaOrderConsumer consumer = consumers.getIfAvailable();
        return Map.of(
                "enabled", kafkaEnabled,
                "topic", kafkaTopic,
                "publishedSinceStart", publisher == null ? 0 : publisher.publishedSinceStart(),
                "receivedSinceStart", consumer == null ? 0 : consumer.receivedSinceStart(),
                "savedSinceStart", consumer == null ? 0 : consumer.savedSinceStart(),
                "lastSavedOrderId", consumer == null ? "" : consumer.lastSavedOrderId());
    }
}
