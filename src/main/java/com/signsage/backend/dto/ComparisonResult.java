package com.signsage.backend.dto;

import java.util.List;

public record ComparisonResult(
        List<ChangeItem> added,
        List<ChangeItem> removed,
        List<ChangeItem> modified
) {
}
