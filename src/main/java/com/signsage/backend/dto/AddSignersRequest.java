package com.signsage.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record AddSignersRequest(
        @NotEmpty @Valid List<SignerRequest> signers
) {
}
