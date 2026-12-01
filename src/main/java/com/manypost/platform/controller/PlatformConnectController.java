package com.manypost.platform.controller;

import com.manypost.platform.dto.PlatformStatusResponse;
import com.manypost.platform.dto.YouTubeConnectStartResponse;
import com.manypost.platform.service.PlatformConnectService;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class PlatformConnectController {

    private final PlatformConnectService connectService;

    public PlatformConnectController(PlatformConnectService connectService) {
        this.connectService = connectService;
    }

    @GetMapping("/platforms/status")
    public List<PlatformStatusResponse> listStatuses() {
        return connectService.listStatuses();
    }

    @GetMapping("/connect/youtube/start")
    public YouTubeConnectStartResponse startYouTubeConnect(
            @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin,
            @RequestParam(value = "frontendOrigin", required = false) String frontendOrigin
    ) {
        String requested = frontendOrigin != null ? frontendOrigin : origin;
        String url = connectService.createYouTubeAuthorizationUrl(requested);
        return new YouTubeConnectStartResponse(url);
    }

    @GetMapping("/connect/youtube/callback")
    public ResponseEntity<Void> handleYouTubeCallback(
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "error", required = false) String error
    ) {
        String redirectTarget = connectService.completeYouTubeCallback(code, state, error);
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(redirectTarget))
                .build();
    }

    @DeleteMapping("/platforms/youtube")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnectYouTube() {
        connectService.disconnectYouTube();
    }
}
