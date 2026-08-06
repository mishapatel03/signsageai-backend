package com.signsage.backend.controller;

import com.signsage.backend.dto.DevSeedResponse;
import com.signsage.backend.security.UserPrincipal;
import com.signsage.backend.service.DevDataSeedService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dev")
@ConditionalOnProperty(name = "dev.seeding.enabled", havingValue = "true")
public class DevDataSeedController {

    private final DevDataSeedService devDataSeedService;

    public DevDataSeedController(DevDataSeedService devDataSeedService) {
        this.devDataSeedService = devDataSeedService;
    }

    @PostMapping("/seed")
    public ResponseEntity<DevSeedResponse> seed(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(devDataSeedService.seed(principal.getUser()));
    }

    @PostMapping("/seed/clear")
    public ResponseEntity<Void> clear(@AuthenticationPrincipal UserPrincipal principal) {
        devDataSeedService.clear(principal.getUser());
        return ResponseEntity.noContent().build();
    }
}
