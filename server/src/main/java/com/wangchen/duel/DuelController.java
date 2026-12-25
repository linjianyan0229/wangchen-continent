package com.wangchen.duel;

import com.wangchen.common.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/duel")
public class DuelController {
    private final DuelService service;
    public DuelController(DuelService service){this.service=service;}
    @PostMapping("/challenge") public ApiResponse<DuelService.DuelResult> challenge(@RequestBody DuelService.DuelRequest request){
        return ApiResponse.ok(service.challenge(request.targetPlayerId()));
    }
    @GetMapping("/logs") public ApiResponse<List<DuelService.DuelLog>> logs(){return ApiResponse.ok(service.logs());}
}
