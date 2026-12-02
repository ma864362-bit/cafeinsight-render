# CafeInsight Render 배포 안내

React 화면과 Spring Boot API를 한 Render 주소에서 제공하는 배포본입니다. 비밀번호, 카카오 키, 기상청 키는 포함하지 않았습니다.

## 자동 검사와 배포

- GitHub에 코드를 올리면 `.github/workflows/ci.yml`이 React 빌드와 Spring Boot 패키징을 검사합니다. 현재 백엔드 테스트 파일은 없어 컴파일과 패키징을 확인합니다.
- `render.yaml`의 `autoDeployTrigger: checksPass`는 검사에 통과한 커밋만 배포하도록 설정합니다. Render에서 기존 Blueprint를 사용 중이라면 변경된 Blueprint를 동기화하세요. 일반 웹 서비스로 만든 경우에는 Render 서비스의 **Settings → Auto-Deploy → After CI Checks Pass**를 선택하세요.
- GitHub 저장소에는 이 폴더의 내용을 저장소 최상위에 넣어야 합니다. `.github`는 숨김 폴더이므로 ZIP에서 파일을 옮길 때 함께 포함됐는지 확인하세요.

## TiDB Starter를 처음 준비할 때

TiDB Starter는 MySQL과 호환되지만 저장 프로시저를 지원하지 않습니다. 일반 `database/setup_all.sql`은 저장 프로시저를 사용하므로, TiDB에서는 이 파일 대신 `database/repair_tidb_setup.sql`을 실행하세요.

1. TiDB SQL Editor에서 `repair_tidb_setup.sql` 전체를 실행합니다.
2. 마지막 SELECT 결과에서 `user_id` 값을 확인합니다.
3. Render의 `CAFE_ADMIN_USER_ID`가 그 값과 같은지 확인합니다. 다르면 Render 서비스의 Environment에서 값을 바꾸고 재배포합니다.

복구 파일은 없는 표를 만들고, 없는 경우에만 시연 관리자와 세 매장을 추가합니다. 실행 후 `SALES`, `COMMERCIAL_AREA_SALES_AVERAGES` 결과가 표시되는지 확인합니다.

## Render 환경변수

- `DB_HOST`: TiDB Connect 화면의 호스트 이름
- `DB_PORT`: 4000 (이미 설정됨)
- `DB_NAME`: cafe_admin_db (이미 설정됨)
- `DB_USER`: TiDB Connect 화면의 전체 사용자 이름
- `DB_PASSWORD`: TiDB Connect 화면에서 설정한 비밀번호
- `DB_SSL_MODE`: VERIFY_IDENTITY (이미 설정됨)
- `CAFE_ADMIN_USER_ID`: 복구 SQL 결과의 user_id
- `KMA_SERVICE_KEY`: 기상청 연동용, 선택
- `VITE_KAKAO_MAP_KEY`: 지도 표시용 JavaScript 키, 선택


배포가 끝나면 서비스 URL에서 웹 화면을, `/api/health`에서 DB 연결을, `/swagger-ui.html`에서 Swagger를 확인할 수 있습니다.

Render 무료 웹 서비스는 15분간 요청이 없으면 잠들고, 다시 접속할 때 약 1분이 걸릴 수 있습니다.

## Redis 캐시

- 외부요인 분석에서 기상청 예보는 15분, 한국은행 경제지표는 6시간 Redis에 보관합니다. 매출과 주문의 원본은 계속 TiDB에 저장합니다.
- `render.yaml`은 Singapore 지역에 무료 Render Key Value 인스턴스 `cafeinsight-cache`를 만들고 내부 주소를 웹 서비스의 `REDIS_URL`에 연결합니다. Blueprint를 동기화하고 배포해야 실제 사이트에 적용됩니다. 같은 Render 워크스페이스에 이미 무료 Key Value가 있다면 무료 인스턴스는 하나만 만들 수 있으므로 기존 인스턴스를 연결하세요.
- 배포 후 `/api/cache/status`에서 `enabled: true`, `connected: true`를 확인합니다. 외부요인 분석을 한 번 열고 다시 조회하면 성공한 자료에 해당하는 `weatherCached` 또는 `economyCached`가 `true`가 됩니다. 외부 API가 실패하면 실패 응답은 캐시하지 않습니다.
- Redis가 일시적으로 끊기면 기존 메모리 캐시 또는 외부 API 요청으로 분석 페이지가 계속 동작합니다. 무료 Key Value의 내용은 재시작 시 사라질 수 있으며 다음 분석 요청에서 다시 채웁니다.
- 로컬에서는 Docker Desktop을 실행한 뒤 이 폴더에서 `docker compose -f redis-compose.yml up -d`를 실행합니다. Eclipse 프로젝트의 `.env`에 `REDIS_ENABLED=true`와 `REDIS_URL=redis://localhost:6379`를 넣고 Spring Boot를 다시 시작하세요. Redis를 쓰지 않을 때는 `REDIS_ENABLED=false`로 둡니다.

## 한 시간 매출 알림

- 07:00~23:00 주문을 사용합니다. 첫 알림은 09:00에 08:00~09:00과 07:00~08:00의 매출을 비교해 생성합니다.
- 이후 23:00까지 매 정각마다 매장별 증가·감소 알림을 만듭니다. DB의 `NOTIFICATIONS` 표에 저장되므로 읽음 상태가 유지됩니다.
- 무료 서버가 잠들었다가 다시 켜지면 시작할 때 오늘의 빠진 구간을 채웁니다. 로그인 후 알림 목록을 조회할 때도 한 번 더 확인합니다.
- 알림 표는 백엔드 첫 실행 때 자동으로 생성됩니다. 수동으로 준비할 경우 `database/repair_tidb_setup.sql`에도 같은 표가 포함돼 있습니다.
- 이 폴더를 GitHub의 Render 연결 저장소에 반영하고 새 배포가 완료되어야 공개 사이트에도 적용됩니다.
