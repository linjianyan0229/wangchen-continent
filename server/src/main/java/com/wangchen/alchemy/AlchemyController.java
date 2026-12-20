package com.wangchen.alchemy;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.alchemy.AlchemyExamService.AlchemyGrade;
import com.wangchen.alchemy.AlchemyExamService.AlchemyPaper;
import com.wangchen.alchemy.AlchemyExamService.AlchemyStatus;
import com.wangchen.alchemy.AlchemyService.AlchemyBrewResult;
import com.wangchen.alchemy.AlchemyService.AlchemyRecipe;
import com.wangchen.common.ApiResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alchemy")
public class AlchemyController {
    private final AlchemyExamService exams;
    private final AlchemyService alchemy;

    public AlchemyController(AlchemyExamService exams, AlchemyService alchemy) {
        this.exams = exams;
        this.alchemy = alchemy;
    }

    public record AlchemyBrewRequest(String recipeCode) {}
    public record AlchemySubmission(long examId, List<Integer> answers) {
        // Do not let Jackson coerce decimal or string values to valid answer indices.
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static AlchemySubmission parse(JsonNode body) {
            JsonNode id = body.path("examId");
            JsonNode choices = body.path("answers");
            if (!id.isIntegralNumber() || !id.canConvertToLong() || !choices.isArray() || choices.size() != 10)
                throw new IllegalArgumentException("试卷编号或答案格式错误");
            List<Integer> answers = new ArrayList<>(10);
            for (JsonNode choice : choices) {
                if (!choice.isIntegralNumber() || !choice.canConvertToInt()) throw new IllegalArgumentException("选项必须为整数");
                answers.add(choice.intValue());
            }
            return new AlchemySubmission(id.longValue(), List.copyOf(answers));
        }
    }

    @GetMapping("/status")
    public ApiResponse<AlchemyStatus> status() { return ApiResponse.ok(exams.status()); }

    public record ExamStartRequest(String targetRank) {}

    @PostMapping("/exam/start")
    public ApiResponse<AlchemyPaper> start(@RequestBody(required=false) ExamStartRequest request) {
        return ApiResponse.ok(exams.startFor(request == null ? null : request.targetRank()));
    }

    @PostMapping("/exam/submit")
    public ApiResponse<AlchemyGrade> submit(@RequestBody AlchemySubmission request) {
        return ApiResponse.ok(exams.submit(request.examId(), request.answers()));
    }

    @GetMapping("/recipes")
    public ApiResponse<List<AlchemyRecipe>> recipes() { return ApiResponse.ok(alchemy.recipes()); }

    @PostMapping("/brew")
    public ApiResponse<AlchemyBrewResult> brew(@RequestBody AlchemyBrewRequest request) {
        return ApiResponse.ok(alchemy.brew(request.recipeCode()));
    }
}
