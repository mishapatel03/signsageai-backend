package com.signsage.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record SignerRequest(
        @NotBlank String name,
        @NotBlank @Email String email
) {
}
