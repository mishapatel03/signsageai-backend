package com.signsage.backend.dto;

public record SigningSessionResponse(
        String documentTitle,
        String presignedUrl,
        String signerName
) {
}
