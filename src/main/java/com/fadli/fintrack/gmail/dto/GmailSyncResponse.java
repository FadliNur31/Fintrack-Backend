package com.fadli.fintrack.gmail.dto;

import java.util.List;

public record GmailSyncResponse(
        int fetched,
        int imported,
        int skipped,
        int uncertain,
        int failed,
        List<GmailSyncItemResponse> items
) {
}
