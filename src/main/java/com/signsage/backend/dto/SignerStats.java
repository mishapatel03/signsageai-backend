package com.signsage.backend.dto;

public record SignerStats(
        int totalInvited,
        int signed,
        int pending,
        int declined,
        int changesRequested
) {
}
