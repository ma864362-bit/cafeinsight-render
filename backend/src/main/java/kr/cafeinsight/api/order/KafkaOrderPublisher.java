package kr.cafeinsight.api.order;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/** Model: waits for the broker acknowledgment before advancing the demo clock. */
@Service
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class KafkaOrderPublisher {
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;
    private final AtomicLong published = new AtomicLong();

    public KafkaOrderPublisher(KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                               @Value("${app.kafka.order-topic}") String topic) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.topic = topic;
    }

    public void publish(OrderEvent event) {
        try {
            kafka.send(topic, event.orderId(), mapper.writeValueAsString(event))
                    .get(10, TimeUnit.SECONDS);
            published.incrementAndGet();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("카프카 주문 전송이 중단됐습니다.", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("카프카 주문 전송에 실패했습니다.", exception);
        }
    }

    public long publishedSinceStart() { return published.get(); }
}
