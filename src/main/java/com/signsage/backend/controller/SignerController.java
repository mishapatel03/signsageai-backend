package com.signsage.backend.controller;

import com.signsage.backend.dto.AddSignersRequest;
import com.signsage.backend.dto.SignerResponse;
import com.signsage.backend.security.UserPrincipal;
import com.signsage.backend.service.SignerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/documents/{documentId}/signers")
public class SignerController {

    private final SignerService signerService;

    public SignerController(SignerService signerService) {
        this.signerService = signerService;
    }

    @PostMapping
    public ResponseEntity<List<SignerResponse>> addSigners(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long documentId,
            @Valid @RequestBody AddSignersRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(signerService.addSigners(principal.getUser(), documentId, request));
    }

    @GetMapping
    public ResponseEntity<List<SignerResponse>> getSigners(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long documentId) {
        return ResponseEntity.ok(signerService.getSigners(principal.getUser(), documentId));
    }

    @DeleteMapping("/{signerId}")
    public ResponseEntity<Void> removeSigner(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long documentId,
            @PathVariable Long signerId) {
        signerService.removeSigner(principal.getUser(), documentId, signerId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/send")
    public ResponseEntity<List<SignerResponse>> send(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long documentId) {
        return ResponseEntity.ok(signerService.sendDocument(principal.getUser(), documentId));
    }

    @PostMapping("/{signerId}/resend")
    public ResponseEntity<SignerResponse> resend(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long documentId,
            @PathVariable Long signerId) {
        return ResponseEntity.ok(signerService.resendInvite(principal.getUser(), documentId, signerId));
    }
}
