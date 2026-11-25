package kr.cafeinsight.api.analysis;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** MVC Controller for the external factors analysis page. */
@RestController
@RequestMapping("/api/analyses/external-factors")
public class ExternalFactorsController {
    private final ExternalFactorsService externalFactors;

    public ExternalFactorsController(ExternalFactorsService externalFactors) {
        this.externalFactors = externalFactors;
    }

    @GetMapping
    public Map<String, Object> analyze(@RequestParam(defaultValue = "all") String storeId,
                                       @RequestParam(defaultValue = "false") boolean refresh) {
        return externalFactors.analyze(storeId, refresh);
    }
}
