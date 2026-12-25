package com.wangchen.sect;

import com.wangchen.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sect")
public class SectSermonController {
    private final SectSermonService service;
    public SectSermonController(SectSermonService service){this.service=service;}
    @GetMapping("/sermon") public ApiResponse<SectSermonService.SermonStatus> status(){return ApiResponse.ok(service.status());}
    @PostMapping("/sermon") public ApiResponse<SectSermonService.SermonResult> sermon(){return ApiResponse.ok(service.sermon());}
}
