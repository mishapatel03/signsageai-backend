package com.signsage.backend.dto;

import java.util.List;

public record DocumentListResponse(
        List<DocumentResponse> documents,
        int page,
        int size,
        long total,
        boolean hasNext
) {
}
