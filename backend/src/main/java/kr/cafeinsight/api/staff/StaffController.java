package kr.cafeinsight.api.staff;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import kr.cafeinsight.api.auth.AuthRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/staff")
public class StaffController {
    private final StaffService staff;

    public StaffController(StaffService staff) { this.staff = staff; }

    @GetMapping("/overview")
    public Map<String, Object> overview(@RequestParam(defaultValue = "7") int days, HttpServletRequest request) {
        return staff.overview((AuthRepository.Account) request.getAttribute("cafeActor"), days);
    }
}
