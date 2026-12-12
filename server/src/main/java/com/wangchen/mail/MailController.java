package com.wangchen.mail;

import com.wangchen.common.ApiResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mails")
public class MailController {
    private final MailService mail;

    public MailController(MailService mail) { this.mail = mail; }

    @GetMapping
    public ApiResponse<MailService.Inbox> list(@RequestParam(defaultValue = "1") int page) {
        return ApiResponse.ok(mail.list(page));
    }

    @PostMapping("/{id}/read")
    public ApiResponse<MailService.Result> read(@PathVariable long id) {
        return ApiResponse.ok(mail.read(id));
    }

    @PostMapping("/{id}/claim")
    public ApiResponse<MailService.Result> claim(@PathVariable long id) {
        return ApiResponse.ok(mail.claim(id));
    }

    @PostMapping("/claim-all")
    public ApiResponse<MailService.Result> claimAll() {
        return ApiResponse.ok(mail.claimAll());
    }

    @DeleteMapping("/cleanup")
    public ApiResponse<MailService.Result> cleanup() {
        return ApiResponse.ok(mail.cleanup());
    }
}
