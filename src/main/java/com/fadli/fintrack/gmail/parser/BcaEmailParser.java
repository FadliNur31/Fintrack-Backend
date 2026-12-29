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

    private BcaEmailParser() {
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
                BCA_FOOTER_LINE,
                receivedAt,
                defaultZoneId
        );
    }
}
