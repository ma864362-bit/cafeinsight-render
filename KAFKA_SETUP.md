# 카프카 주문 연동

## 주문이 처리되는 순서

1. `DemoOrderScheduler`가 `realtime_orders.json`에서 현재 시각에 도달한 주문을 고릅니다.
2. 카프카를 켜면 `KafkaOrderPublisher`가 `cafe.orders.v1` 주제로 주문을 보냅니다.
3. `KafkaOrderConsumer`가 메시지를 받아 `OrderWriteService`에 전달합니다.
4. `OrderWriteService`가 주문 상세(`SALES_ORDERS`), 일별 매출(`SALES`), 시간대별 매출(`SALES_HOURLY`)을 한 DB 트랜잭션으로 저장합니다.
5. 화면은 기존 API에서 DB 매출과 주문을 조회합니다. 카프카 메시지는 브라우저로 직접 가지 않습니다.

같은 메시지가 다시 전달되어도 `SALES_ORDERS.order_id` 기본 키를 확인해 매출을 두 번 더하지 않습니다. 사이트를 처음 열었을 때 지난 주문을 오늘 날짜에 맞추는 작업은 기존 DB 일괄 저장 방식을 사용합니다. 카프카는 이후 들어오는 실시간 주문에 사용됩니다.
형식이 잘못된 메시지는 `cafe.orders.v1.DLT` 주제에 보관합니다. DB가 잠시 실패하면 메시지를 버리지 않고 재시도합니다.

## 로컬 실행

Docker Desktop을 시작하고, Eclipse 프로젝트 폴더에서 다음 명령을 실행합니다.

```powershell
docker compose -f kafka-compose.yml up -d
```

Eclipse 프로젝트의 `.env`에 다음 항목을 넣고 Spring Boot를 다시 시작합니다.

```ini
KAFKA_ENABLED=true
KAFKA_BOOTSTRAP_SERVERS=localhost:9092
```

이미 있는 DB와 API 키 설정은 유지합니다. `KAFKA_ENABLED=false`이면 카프카 없이 기존 DB 직접 저장 방식으로 동작합니다. 카프카를 켠 상태에서 브로커가 끊기면 새 실시간 주문 전송은 실패 후 다음 스케줄에 재시도합니다.

`http://localhost:8080/api/orders/kafka-status`에서 `enabled: true`를 확인합니다. 새 주문 시각이 지나면 `publishedSinceStart`, `receivedSinceStart`, `savedSinceStart`가 증가합니다. 값은 서버를 재시작하면 0으로 돌아갑니다. 주문과 매출 자체는 MySQL에 남습니다.

## Render 배포

Render 웹 서비스만으로는 이 로컬 카프카 컨테이너에 접속할 수 없습니다. 별도 카프카 브로커를 준비한 뒤 Render 환경 변수에 연결 정보를 입력합니다.

| 환경 변수 | 입력 값 |
| --- | --- |
| `KAFKA_ENABLED` | 연결 설정을 마친 뒤 `true` |
| `KAFKA_BOOTSTRAP_SERVERS` | 브로커가 안내한 접속 주소 |
| `KAFKA_ORDER_TOPIC` | 기본 `cafe.orders.v1`; 브로커에 이 주제와 `cafe.orders.v1.DLT`를 생성 |
| `KAFKA_GROUP_ID` | 기본 `cafeinsight-orders` |
| `KAFKA_SECURITY_PROTOCOL` | 브로커가 안내한 값, 예: `SASL_SSL` |
| `KAFKA_SASL_MECHANISM` | 브로커가 안내한 값, 예: `PLAIN` |
| `KAFKA_SASL_JAAS_CONFIG` | 브로커에서 발급한 사용자명과 비밀번호를 넣은 JAAS 설정 |

연결 정보가 없다면 `KAFKA_ENABLED=false`를 유지합니다. 이때 배포 사이트는 기존처럼 DB에 직접 저장합니다. 브로커 설정을 입력한 후 서비스를 재시작하고 `/api/orders/kafka-status`를 확인합니다. Render에는 현재 외부 브로커 정보가 없으므로 카프카가 아직 켜져 있지 않습니다.

데이터베이스 테이블을 새로 만들 필요는 없습니다.
로컬과 Render가 같은 외부 브로커를 사용한다면 서로 다른 주제를 설정해야 주문이 다른 DB로 전달되지 않습니다.
