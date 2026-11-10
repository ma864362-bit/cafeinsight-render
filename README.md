# CafeInsight Render 배포 묶음

이 폴더는 현재 React와 Spring Boot 프로젝트의 소스를 하나로 묶은 배포용 프로젝트입니다. React 웹 화면은 Spring Boot 안에 포함되므로 웹사이트와 API가 **같은 Render 주소**를 사용합니다. `.env`, `.env.local` 같은 환경 파일과 키 값은 복사하지 않았습니다.

## Render에 올리기

1. `render-deploy` 폴더 안의 파일들을 GitHub 저장소 하나에 올립니다. Private 저장소를 사용해도 됩니다. `.env` 파일이나 키를 GitHub에 올리지 마세요.
2. TiDB Cloud Starter에서 MySQL 호환 클러스터를 만듭니다. TiDB의 Connect 화면에서 호스트, 전체 사용자명, 비밀번호를 준비합니다.
3. TiDB에 `database/setup_all.sql`을 실행합니다.
4. 시연 관리자 행을 하나 만듭니다. 예: `INSERT INTO USERS (email, password_hash, user_name) VALUES ('demo@cafeinsight.local', 'demo-only', '시연 관리자');` 반환된 `user_id`를 확인합니다. 이 앱의 로그인은 시연용이며 `password_hash` 값은 로그인에 사용하지 않습니다.
5. `database/seed_demo_stores.sql`에서 `@admin_user_id = 1`을 방금 확인한 ID로 바꿔 실행합니다.
6. Render에서 **New → Blueprint**를 선택하고 GitHub 저장소를 연결합니다. Render가 `DB_HOST`, `DB_USER`, `DB_PASSWORD`, `CAFE_ADMIN_USER_ID`, `KMA_SERVICE_KEY`, `VITE_KAKAO_MAP_KEY`를 입력하라고 하면 각 값을 넣고 Blueprint를 적용합니다.
   - `CAFE_ADMIN_USER_ID`: 4번에서 확인한 `user_id`
   - `VITE_KAKAO_MAP_KEY`: 카카오 JavaScript 키. 지도 기능을 사용하지 않으면 비워 둘 수 있습니다.
   - `KMA_SERVICE_KEY`: 기상청 연동을 사용하지 않으면 비워 둘 수 있습니다.
7. 배포가 끝나면 하나의 `onrender.com` 주소에서 React 화면과 API를 함께 사용할 수 있습니다. Swagger UI는 그 주소 뒤에 `/swagger-ui.html`을 붙여 엽니다.

## DB 연결 값

- `DB_HOST`: TiDB Connect 화면의 호스트 이름
- `DB_PORT`: `4000`으로 설정됨
- `DB_NAME`: `cafe_admin_db`
- `DB_USER`: 인스턴스 접두사가 포함된 전체 사용자명
- `DB_PASSWORD`: TiDB 연결 비밀번호
- `DB_SSL_MODE`: `VERIFY_IDENTITY`로 TLS 인증

Render Blueprint에는 실제 비밀번호나 API 키를 쓰지 않았습니다. 비밀값은 Render 대시보드에만 입력하세요. 카카오 JavaScript 키는 웹 페이지에서 사용되는 키이므로, Kakao Developers에서 배포 후 Render 도메인만 허용하도록 설정하세요.

## 무료 플랜 참고

Render 무료 웹 서비스는 15분 동안 요청이 없으면 잠들며, 다음 접속 때 다시 시작하는 데 약 1분 걸릴 수 있습니다. 시연용 무료 서비스이며, DB 사용량은 TiDB의 무료 한도를 따릅니다.
