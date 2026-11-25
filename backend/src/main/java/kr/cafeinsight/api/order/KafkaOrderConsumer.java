package kr.cafeinsight.api.order;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/** Model: Kafka delivery is at least once; OrderWriteService makes retries safe. */
@Service
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class KafkaOrderConsumer {
    private static final Logger log = LoggerFactory.getLogger(KafkaOrderConsumer.class);
    private final ObjectMapper mapper;
    private final OrderWriteService writes;
    private final KafkaTemplate<String, String> kafka;
    private final String deadLetterTopic;
    private final AtomicLong received = new AtomicLong();
    private final AtomicLong saved = new AtomicLong();
    private volatile String lastSavedOrderId = "";

    public KafkaOrderConsumer(ObjectMapper mapper, OrderWriteService writes,
                              KafkaTemplate<String, String> kafka,
                              @Value("${app.kafka.order-topic}") String topic) {
        this.mapper = mapper;
        this.writes = writes;
        this.kafka = kafka;
        this.deadLetterTopic = topic + ".DLT";
    }

    @KafkaListener(topics = "${app.kafka.order-topic}")
    public void consume(String json) throws Exception {
        OrderEvent event;
        try {
            event = mapper.readValue(json, OrderEvent.class);
            if (event == null) throw new IllegalArgumentException("주문 이벤트가 비어 있습니다.");
            event.validate();
            if (!mapper.readTree(event.itemsJson()).isArray()) {
                throw new IllegalArgumentException("주문 메뉴 형식이 올바르지 않습니다.");
            }
        } catch (Exception invalid) {
            kafka.send(deadLetterTopic, json).get(10, TimeUnit.SECONDS);
            log.warn("잘못된 카프카 주문 메시지를 {}에 보관했습니다.", deadLetterTopic, invalid);
            return;
        }
        boolean inserted = writes.save(event);
        received.incrementAndGet();
        if (inserted) {
            saved.incrementAndGet();
            lastSavedOrderId = event.orderId();
        }
    }

    public long receivedSinceStart() { return received.get(); }
    public long savedSinceStart() { return saved.get(); }
    public String lastSavedOrderId() { return lastSavedOrderId; }
}
