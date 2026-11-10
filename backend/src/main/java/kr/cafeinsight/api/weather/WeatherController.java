package kr.cafeinsight.api.weather;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/weather")
public class WeatherController {
    private final WeatherService weatherService;

    public WeatherController(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    @GetMapping("/test")
    public Map<String, Object> test(
            @RequestParam(defaultValue = "60") int nx,
            @RequestParam(defaultValue = "127") int ny) {
        return weatherService.testForecast(nx, ny);
    }
}
