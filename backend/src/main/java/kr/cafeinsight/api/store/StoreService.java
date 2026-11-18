package kr.cafeinsight.api.store;

import kr.cafeinsight.api.common.CommonCodeService;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StoreService {
    private static final Set<String> PROTECTED_AREA_CODES = Set.of(
            "SEOUL-ALLEY-INDEPENDENCE-01",
            "SEOUL-TRADITIONAL-MANGWON",
            "SEOUL-DEVELOPED-GANGNAM");

    private final JdbcTemplate jdbc;
    private final long adminUserId;
    private final CommonCodeService commonCodes;

    public StoreService(JdbcTemplate jdbc, CommonCodeService commonCodes,
                        @Value("${app.admin-user-id:0}") long adminUserId) {
        this.jdbc = jdbc;
        this.commonCodes = commonCodes;
        this.adminUserId = adminUserId;
    }

    // 화면에 보여 줄 매장 정보만 DB에서 읽습니다. '삭제됨' 상태의 매장은 제외합니다.
    public List<StoreDto> findAll() {
        return jdbc.query("""
                SELECT s.store_id, s.store_name, s.store_address,
                       area_code.code_name AS area_type,
                       s.manager_name, s.opening_hours,
                       status_code.code_name AS status, a.area_name, a.area_code
                FROM STORES s
                JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
                JOIN COMMON_CODES area_code
                  ON area_code.group_code = 'AREA_TYPE' AND area_code.code = s.area_type
                JOIN COMMON_CODES status_code
                  ON status_code.group_code = 'STORE_STATUS' AND status_code.code = s.status
                WHERE s.status <> 'DELETED'
                ORDER BY s.store_id
                """, (rs, rowNum) -> mapRow(
                rs.getLong("store_id"), rs.getString("store_name"), rs.getString("store_address"),
                rs.getString("area_name"), rs.getString("area_type"), rs.getString("status"),
                rs.getString("manager_name"), rs.getString("opening_hours"),
                rs.getString("area_code")));
    }

    // 매장 하나를 추가합니다. 상권 행과 매장 행을 한 번에 저장합니다.
    @Transactional
    public StoreDto create(CreateStoreRequest request) {
        if (adminUserId <= 0 || jdbc.queryForObject("SELECT COUNT(*) FROM USERS WHERE user_id = ?", Integer.class, adminUserId) == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CAFE_ADMIN_USER_ID가 USERS 테이블의 관리자 ID와 일치해야 합니다.");
        }

        KeyHolder areaKey = new GeneratedKeyHolder();
        String areaCode = "CUSTOM-" + UUID.randomUUID();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO COMMERCIAL_AREAS (area_name, area_code) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, request.region().trim());
            statement.setString(2, areaCode);
            return statement;
        }, areaKey);
        long areaId = areaKey.getKey().longValue();
        String areaTypeCode = commonCodes.resolveCode(CommonCodeService.AREA_TYPE, request.areaType().trim());

        KeyHolder storeKey = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO STORES
                      (user_id, area_id, store_name, store_address, area_type, brand_name,
                       base_daily_sales, manager_name, opening_hours, status)
                    VALUES (?, ?, ?, ?, ?, ?, 0, ?, ?, 'OPERATING')
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, adminUserId);
            statement.setLong(2, areaId);
            statement.setString(3, request.name().trim());
            statement.setString(4, request.region().trim());
            statement.setString(5, areaTypeCode);
            statement.setString(6, "Cafe Insight");
            statement.setString(7, request.manager().trim());
            statement.setString(8, request.hours().trim());
            return statement;
        }, storeKey);

        return findById(storeKey.getKey().longValue());
    }

    // 삭제 대신 상태를 바꾸어 과거 매출 기록이 외래 키 때문에 사라지지 않게 합니다.
    @Transactional
    public void delete(long storeId) {
        List<String> areaCodes = jdbc.query("""
                SELECT a.area_code
                FROM STORES s
                JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
                WHERE s.store_id = ? AND s.status <> 'DELETED'
                """, (rs, rowNum) -> rs.getString("area_code"), storeId);
        if (areaCodes.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "매장을 찾을 수 없습니다.");
        if (PROTECTED_AREA_CODES.contains(areaCodes.get(0))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "기본 매장 3개는 삭제할 수 없습니다.");
        }
        int changed = jdbc.update("UPDATE STORES SET status = 'DELETED' WHERE store_id = ? AND status <> 'DELETED'", storeId);
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "매장을 찾을 수 없습니다.");
    }

    private StoreDto findById(long id) {
        return jdbc.queryForObject("""
                SELECT s.store_id, s.store_name, s.store_address,
                       area_code.code_name AS area_type,
                       s.manager_name, s.opening_hours,
                       status_code.code_name AS status, a.area_name, a.area_code
                FROM STORES s
                JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
                JOIN COMMON_CODES area_code
                  ON area_code.group_code = 'AREA_TYPE' AND area_code.code = s.area_type
                JOIN COMMON_CODES status_code
                  ON status_code.group_code = 'STORE_STATUS' AND status_code.code = s.status
                WHERE s.store_id = ?
                """, (rs, rowNum) -> mapRow(
                rs.getLong("store_id"), rs.getString("store_name"), rs.getString("store_address"),
                rs.getString("area_name"), rs.getString("area_type"), rs.getString("status"),
                rs.getString("manager_name"), rs.getString("opening_hours"),
                rs.getString("area_code")), id);
    }

    private StoreDto mapRow(long id, String name, String region, String area, String areaType,
                            String status, String manager, String hours, String areaCode) {
        // DB의 이름을 React 화면에서 사용하는 이름으로 바꿔 줍니다.
        return new StoreDto(String.valueOf(id), name, region, area, areaType,
                "ST-" + String.format("%03d", id), status, manager, hours,
                !PROTECTED_AREA_CODES.contains(areaCode));
    }
}
