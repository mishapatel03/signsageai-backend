package com.signsage.backend.dto;

public record IndexDocumentResponse(
        boolean indexed,
        int pageCount,
        int chunkCount
) {
}
