package com.fadli.fintrack.gmail.parser;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

final class BcaEmailParser {

    static final String BANK_NAME = "BCA";

    private static final Pattern BCA_FOOTER_LINE = Pattern.compile(
            "(?i)(this\\s+email\\s+is\\s+generated\\s+automatically|please\\s+do\\s+not\\s+send\\s+a\\s+response|for\\s+inquiries\\s+and\\s+other\\s+banking\\s+information|please\\s+save\\s+this\\s+email\\s+as\\s+your\\s+transaction\\s+reference|if\\s+you\\s+do\\s+not\\s+recognize\\s+this\\s+transaction|halo\\s*bca|bca\\.co\\.id|whatsapp\\s+bca|best\\s+regards|pt\\.?\\s+bank\\s+central\\s+asia)"
    );

    private static final Pattern BCA_COUNTERPARTY_LINE = Pattern.compile(
            "(?i)^\\s*(?:payment\\s+to|merchant\\s+name|nama\\s+merchant|merchant(?!\\s+(?:location|pan|id|city|category|code)\\b)|nama\\s+penerima|penerima|beneficiary|recipient|tujuan\\s+transfer|tujuan|transfer\\s+ke|nama\\s+pengirim|pengirim|sender)\\s*(?:[:=\\-]\\s*|\\s+)(.+)$"
    );
    private static final Pattern BCA_STANDALONE_COUNTERPARTY_LABEL = Pattern.compile(
            "(?i)^\\s*(?:payment\\s+to|merchant\\s+name|nama\\s+merchant|merchant|nama\\s+penerima|penerima|beneficiary|recipient|tujuan\\s+transfer|tujuan|nama\\s+pengirim|pengirim|sender)\\s*[:=\\-]?\\s*$"
    );

    private BcaEmailParser() {
    }

    static EmailParseResult parse(
            String messageId,
            String subject,
            List<String> rawLines,
            Instant receivedAt,
            ZoneId defaultZoneId) {
        List<String> contentLines = TransactionEmailParser.filterRelevantLines(rawLines, BCA_FOOTER_LINE);
        String counterparty = TransactionEmailParser.extractLabeledValue(
                contentLines,
                BCA_COUNTERPARTY_LINE,
                BCA_STANDALONE_COUNTERPARTY_LABEL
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
