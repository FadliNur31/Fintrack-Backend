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

    private static final Pattern MANDIRI_COUNTERPARTY_LINE = Pattern.compile(
            "(?i)^\\s*(?:nama\\s+penerima|penerima|nama\\s+merchant|merchant(?!\\s+(?:location|pan|id|city|category|code)\\b)|penyedia\\s+jasa|biller|tujuan\\s+transfer|tujuan|nama\\s+pengirim|pengirim)\\s*(?:[:=\\-]\\s*|\\s+)(.+)$"
    );
    private static final Pattern MANDIRI_STANDALONE_COUNTERPARTY_LABEL = Pattern.compile(
            "(?i)^\\s*(?:nama\\s+penerima|penerima|nama\\s+merchant|merchant|penyedia\\s+jasa|biller|tujuan\\s+transfer|tujuan|nama\\s+pengirim|pengirim)\\s*[:=\\-]?\\s*$"
    );

    private MandiriEmailParser() {
    }

    static EmailParseResult parse(
            String messageId,
            String subject,
            List<String> rawLines,
            Instant receivedAt,
            ZoneId defaultZoneId) {
        List<String> contentLines = TransactionEmailParser.filterRelevantLines(rawLines, MANDIRI_FOOTER_LINE);
        String counterparty = TransactionEmailParser.extractLabeledValue(
                contentLines,
                MANDIRI_COUNTERPARTY_LINE,
                MANDIRI_STANDALONE_COUNTERPARTY_LABEL
        );
        String note = TransactionEmailParser.extractNote(contentLines);
        String description = TransactionEmailParser.formatDescription(subject, counterparty, note);
        String reference = TransactionEmailParser.extractReference(contentLines);

        return TransactionEmailParser.assembleResult(
                messageId,
                BANK_NAME,
                subject,
                contentLines,
                description,
                reference,
                receivedAt,
                defaultZoneId
        );
    }
}
