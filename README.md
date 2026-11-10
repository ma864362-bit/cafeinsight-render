# CafeInsight Render 배포 안내

React 화면과 Spring Boot API를 한 Render 주소에서 제공하는 배포본입니다. 비밀번호, 카카오 키, 기상청 키는 포함하지 않았습니다.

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
