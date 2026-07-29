package com.signsage.backend.dto;

import java.util.List;

public record AskResponse(
        String answer,
        List<Integer> citedPages,
        int chunksUsed
) {
}
