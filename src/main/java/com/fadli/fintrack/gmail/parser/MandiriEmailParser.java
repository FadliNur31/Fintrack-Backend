package com.fadli.fintrack.gmail.parser;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

final class MandiriEmailParser {

    static final String BANK_NAME = "Mandiri";

    private static final Pattern MANDIRI_FOOTER_LINE = Pattern.compile(
            "(?i)(simpan\\s+email\\s+ini\\s+sebagai\\s+referensi|terima\\s+kasih\\s+telah\\s+bertransaksi\\s+di\\s+aplikasi\\s+livin|mandiri\\s+call\\s+14000|pt\\.?\\s+bank\\s+mandiri)"
    );

    private MandiriEmailParser() {
    }

    static EmailParseResult parse(
            String messageId,
            String subject,
            List<String> rawLines,
            Instant receivedAt,
            ZoneId defaultZoneId) {
        return TransactionEmailParser.parseWithFooter(
                messageId,
                BANK_NAME,
                subject,
                rawLines,
                MANDIRI_FOOTER_LINE,
                receivedAt,
                defaultZoneId
        );
    }
}
