package com.signsage.backend.controller;

import com.signsage.backend.dto.ComparisonResponse;
import com.signsage.backend.dto.DeclineRequest;
import com.signsage.backend.dto.RequestChangesRequest;
import com.signsage.backend.dto.SignRequest;
import com.signsage.backend.dto.SigningSessionResponse;
import com.signsage.backend.dto.SignerResponse;
import com.signsage.backend.service.DocumentComparisonService;
import com.signsage.backend.service.SigningService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/sign")
public class SignController {

    private final SigningService signingService;
    private final DocumentComparisonService documentComparisonService;

    public SignController(SigningService signingService,
                          DocumentComparisonService documentComparisonService) {
        this.signingService = signingService;
        this.documentComparisonService = documentComparisonService;
    }

    @GetMapping("/{token}")
    public ResponseEntity<SigningSessionResponse> getSigningSession(@PathVariable String token) {
        return ResponseEntity.ok(signingService.getSigningSession(token));
    }

    @PostMapping("/{token}")
    public ResponseEntity<SignerResponse> sign(
            @PathVariable String token,
            @Valid @RequestBody SignRequest request) {
        return ResponseEntity.ok(signingService.sign(token, request.signatureImage()));
    }

    @PostMapping("/{token}/decline")
    public ResponseEntity<SignerResponse> decline(
            @PathVariable String token,
            @RequestBody(required = false) DeclineRequest request) {
        String reason = request != null ? request.reason() : null;
        return ResponseEntity.ok(signingService.decline(token, reason));
    }

    @PostMapping("/{token}/request-changes")
    public ResponseEntity<SignerResponse> requestChanges(
            @PathVariable String token,
            @Valid @RequestBody RequestChangesRequest request) {
        return ResponseEntity.ok(signingService.requestChanges(token, request.comment()));
    }

    @GetMapping("/{token}/comparison")
    public ResponseEntity<ComparisonResponse> getComparison(@PathVariable String token) {
        return ResponseEntity.ok(documentComparisonService.compareWithPrevious(signingService.findDocumentForSigning(token)));
    }
}
