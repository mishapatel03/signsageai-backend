package com.signsage.backend.dto;

import jakarta.validation.constraints.NotBlank;

public record SignRequest(
        @NotBlank String signatureImage
) {
}
