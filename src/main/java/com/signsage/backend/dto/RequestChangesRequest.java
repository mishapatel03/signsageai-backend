package com.signsage.backend.dto;

import jakarta.validation.constraints.NotBlank;

public record RequestChangesRequest(
        @NotBlank(message = "Comment is required")
        String comment
) {
}
