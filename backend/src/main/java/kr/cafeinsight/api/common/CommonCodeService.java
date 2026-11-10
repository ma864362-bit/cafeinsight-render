package kr.cafeinsight.api.common;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CommonCodeService {
    public static final String TIME_SLOT = "TIME_SLOT";
    public static final String AREA_TYPE = "AREA_TYPE";

    private final JdbcTemplate jdbc;

    public CommonCodeService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String findTimeSlotCode(int hour) {
        if (hour < 0 || hour > 23) {
            throw new IllegalArgumentException("시간은 0부터 23까지 입력해야 합니다.");
        }
        List<String> codes = jdbc.query("""
                SELECT code
                FROM COMMON_CODES
                WHERE group_code = ? AND is_active = 1
                  AND CAST(value1 AS UNSIGNED) <= ?
                  AND ? < CAST(value2 AS UNSIGNED)
                ORDER BY sort_order
                LIMIT 1
                """, (rs, rowNum) -> rs.getString("code"), TIME_SLOT, hour, hour);
        if (codes.isEmpty()) {
            throw new IllegalStateException("TIME_SLOT 공통코드에 해당 시간대가 없습니다: " + hour);
        }
        return codes.get(0);
    }

    public String resolveCode(String groupCode, String codeOrName) {
        List<String> codes = jdbc.query("""
                SELECT code
                FROM COMMON_CODES
                WHERE group_code = ? AND is_active = 1
                  AND (code = ? OR code_name = ?)
                ORDER BY sort_order
                LIMIT 1
                """, (rs, rowNum) -> rs.getString("code"), groupCode, codeOrName, codeOrName);
        if (codes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    groupCode + " 공통코드에서 값을 찾을 수 없습니다: " + codeOrName);
        }
        return codes.get(0);
    }
}
