package com.fadli.fintrack.gmail.parser;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BankNameDetector {

    private static final Pattern EMAIL_DOMAIN_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");

    private static final Pattern EXCLUDED_SIGNATURE_LINE = Pattern.compile(
            "(?i)^\\s*(?:acquirer|pengakuisisi|nama\\s+penerima|penerima|nama\\s+pengirim|pengirim|tujuan\\s+transfer|tujuan|transfer\\s+ke|payment\\s+to|merchant|beneficiary|recipient|sender)\\b"
    );
    private static final Pattern STANDALONE_EXCLUDED_LABEL = Pattern.compile(
            "(?i)^\\s*(?:acquirer|pengakuisisi|nama\\s+penerima|penerima|nama\\s+pengirim|pengirim|tujuan\\s+transfer|tujuan|payment\\s+to|merchant|beneficiary|recipient|sender)\\s*[:=\\-]?\\s*$"
    );

    private static final List<DomainRule> DOMAIN_RULES = List.of(
            new DomainRule("bca.co.id", "BCA"),
            new DomainRule("bankmandiri.co.id", "Mandiri"),
            new DomainRule("bni.co.id", "BNI"),
            new DomainRule("bri.co.id", "BRI"),
            new DomainRule("seabank.co.id", "SeaBank"),
            new DomainRule("jago.com", "Jago"),
            new DomainRule("bankbsi.co.id", "BSI"),
            new DomainRule("bsi.co.id", "BSI"),
            new DomainRule("cimbniaga.co.id", "CIMB Niaga"),
            new DomainRule("permatabank.co.id", "Permata"),
            new DomainRule("permata.co.id", "Permata"),
            new DomainRule("ocbc.id", "OCBC"),
            new DomainRule("ocbcnisp.com", "OCBC"),
            new DomainRule("danamon.co.id", "Danamon"),
            new DomainRule("blubybcadigital.id", "blu"),
            new DomainRule("bcadigital.co.id", "blu")
    );

    private static final List<SignatureRule> SIGNATURE_RULES = List.of(
            new SignatureRule(Pattern.compile("(?i)\\b(mybca|klikbca|halo\\s+bca|pt\\s+bank\\s+central\\s+asia)\\b"), "BCA"),
            new SignatureRule(Pattern.compile("(?i)\\b(livin'?(?:\\s+by\\s+mandiri)?|mandiri\\s+call|pt\\s+bank\\s+mandiri)\\b"), "Mandiri"),
            new SignatureRule(Pattern.compile("(?i)\\b(wondr\\s+by\\s+bni|bni\\s+mobile|pt\\s+bank\\s+negara\\s+indonesia)\\b"), "BNI"),
            new SignatureRule(Pattern.compile("(?i)\\b(brimo|bri\\s+call|pt\\s+bank\\s+rakyat\\s+indonesia)\\b"), "BRI"),
            new SignatureRule(Pattern.compile("(?i)\\b(seabank\\s+indonesia|pt\\s+bank\\s+seabank)\\b"), "SeaBank"),
            new SignatureRule(Pattern.compile("(?i)\\b(bank\\s+jago|pt\\s+bank\\s+jago)\\b"), "Jago"),
            new SignatureRule(Pattern.compile("(?i)\\b(byond\\s+by\\s+bsi|bsi\\s+mobile|bank\\s+syariah\\s+indonesia)\\b"), "BSI")
    );

    private BankNameDetector() {
    }

    static String detect(String fromHeader, String subject, List<String> rawLines) {
        String fromDomainBank = detectFromSender(fromHeader);
        if (fromDomainBank != null) {
            return fromDomainBank;
        }
        return detectFromSignatures(subject, rawLines);
    }

    private static String detectFromSender(String fromHeader) {
        if (fromHeader == null || fromHeader.isBlank()) {
            return null;
        }
        Matcher matcher = EMAIL_DOMAIN_PATTERN.matcher(fromHeader);
        if (!matcher.find()) {
            return null;
        }
        String domain = matcher.group(1).toLowerCase(Locale.ROOT);
        for (DomainRule rule : DOMAIN_RULES) {
            if (domain.equals(rule.suffix()) || domain.endsWith("." + rule.suffix())) {
                return rule.bankName();
            }
        }
        return null;
    }

    private static String detectFromSignatures(String subject, List<String> rawLines) {
        StringBuilder candidate = new StringBuilder();
        if (subject != null && !subject.isBlank()) {
            candidate.append(subject).append('\n');
        }
        if (rawLines != null) {
            boolean skipNext = false;
            for (String line : rawLines) {
                if (skipNext) {
                    skipNext = false;
                    continue;
                }
                if (STANDALONE_EXCLUDED_LABEL.matcher(line).matches()) {
                    skipNext = true;
                    continue;
                }
                if (EXCLUDED_SIGNATURE_LINE.matcher(line).find()) {
                    continue;
                }
                candidate.append(line).append('\n');
            }
        }

        String searchable = candidate.toString();
        for (SignatureRule rule : SIGNATURE_RULES) {
            if (rule.pattern().matcher(searchable).find()) {
                return rule.bankName();
            }
        }
        return null;
    }

    private record DomainRule(String suffix, String bankName) {
    }

    private record SignatureRule(Pattern pattern, String bankName) {
    }
}
