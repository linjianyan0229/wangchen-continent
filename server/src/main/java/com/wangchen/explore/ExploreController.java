package com.wangchen.explore;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/explore")
public class ExploreController {
    private final ExploreService explore;

    public ExploreController(ExploreService explore) {
        this.explore = explore;
    }

    @GetMapping("/regions")
    public ApiResponse<Map<String, Object>> regions() {
        return ApiResponse.ok(explore.regions());
    }

    @PostMapping("/step")
    public ApiResponse<Map<String, Object>> step(@RequestBody(required = false) StepRequest request) {
        return ApiResponse.ok(explore.step(request == null ? null : request.regionCode()));
    }

    @PostMapping("/region")
    public ApiResponse<Map<String, Object>> region(@RequestBody StepRequest request) {
        if (request == null || request.regionCode() == null || request.regionCode().isBlank())
            throw new BusinessException(400, "请选择探索地区");
        return ApiResponse.ok(explore.switchRegion(request.regionCode()));
    }

    @PostMapping("/choice")
    public ApiResponse<Map<String, Object>> choice(@RequestBody ChoiceRequest request) {
        if (request == null) throw new BusinessException(400, "请提供 eventCode 和 choiceCode");
        return ApiResponse.ok(explore.choice(request.eventCode(), request.choiceCode()));
    }

    public record StepRequest(String regionCode) { }

    public record ChoiceRequest(String eventCode, @JsonAlias("code") String choiceCode) { }
}
