package com.signsage.backend.dto;

import java.util.List;

public record ComparisonResponse(
        boolean hasPreviousVersion,
        Integer previousVersionNumber,
        int currentVersionNumber,
        List<ChangeItem> added,
        List<ChangeItem> removed,
        List<ChangeItem> modified
) {
}
