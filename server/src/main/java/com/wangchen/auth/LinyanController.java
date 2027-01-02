package com.wangchen.auth;

import com.wangchen.common.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth/linyan")
@SecurityRequirements
public class LinyanController {
    private final LinyanService service;
    private final ClientIpResolver ips;

    LinyanController(LinyanService service, ClientIpResolver ips) {
        this.service = service;
        this.ips = ips;
    }

    // The wire format is a JSON object. Keep its bytes intact until the signature has been verified.
    public record PlatformEvent(String event, String gameId, String slug, long timestamp,
                                String launchId, String openId) {}

    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = PlatformEvent.class)))
    @PostMapping(value = "/push", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LinyanService.PlatformPushResponse> platformPush(@RequestHeader HttpHeaders headers,
                                                                           @RequestBody byte[] raw) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.push(headers, raw));
    }

    public record PlatformLogin(String sessionToken, String ticket, String gameId) {}

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> platformLogin(@RequestBody PlatformLogin login,
                                                                         HttpServletRequest request) {
        var session = service.login(login.sessionToken(), login.ticket(), login.gameId(), ips.resolve(request));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(session));
    }
}
