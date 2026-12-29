package com.fadli.fintrack.gmail.parser;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MonetaryAmountExtractor {

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999.9999");

    private static final String CURRENCY_PREFIX = "(IDR|Rp\\.?|USD|US\\$|SGD|S\\$|EUR|€|GBP|£|MYR|RM|JPY|¥|AUD|A\\$|\\$)";
    private static final String CURRENCY_ISO = "(IDR|USD|SGD|EUR|GBP|MYR|JPY|AUD)";
    private static final String NUMBER_TOKEN = "([0-9](?:[0-9.,]{0,29}[0-9])?(?:,-|\\.-)?)";
    private static final String MONEY_VALUE_GROUP =
            "(?:" + CURRENCY_PREFIX + "\\s*" + NUMBER_TOKEN + "|" + NUMBER_TOKEN + "\\s*" + CURRENCY_ISO + ")(?![A-Za-z0-9])";

    private static final Pattern PREFIX_AMOUNT_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9/_-])" + CURRENCY_PREFIX + "\\s*" + NUMBER_TOKEN + "(?![A-Za-z0-9])",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SUFFIX_AMOUNT_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9.,/_-])" + NUMBER_TOKEN + "\\s*" + CURRENCY_ISO + "(?![A-Za-z0-9])",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PRIORITY_TOTAL_LABEL = Pattern.compile(
            "(?i)(?:\\btotal\\s+(?:pembayaran|transaksi|transfer|bayar|debet|debit|pembelian|tagihan|amount|payment|paid|charged)|^total)(?:\\s*[:=\\-]\\s*|\\s+)" + MONEY_VALUE_GROUP
    );
    private static final Pattern PRIORITY_AMOUNT_LABEL = Pattern.compile(
            "(?i)\\b(?:nominal\\s+(?:transaksi|transfer|pembayaran|pembelian)|jumlah\\s+(?:transaksi|transfer|pembayaran|pembelian)|nilai\\s+transaksi|transaction\\s+amount|payment\\s+amount|transfer\\s+amount|debit\\s+amount|credit\\s+amount|nominal|jumlah|amount|sebesar)(?:\\s*[:=\\-]\\s*|\\s+)" + MONEY_VALUE_GROUP
    );
    private static final Pattern NON_AMOUNT_LINE = Pattern.compile(
            "(?i)\\b(saldo|balance|biaya\\s+admin|admin\\s+fee|biaya\\s+transaksi|service\\s+fee|limit|cashback\\s+hingga|poin|points?|no\\.?\\s*rekening|account\\s+number|nomor\\s+kartu|card\\s+number|referensi|reference|rrn)\\b"
    );

    private MonetaryAmountExtractor() {
    }

    static boolean containsAmountToken(String text) {
        return PREFIX_AMOUNT_PATTERN.matcher(text).find() || SUFFIX_AMOUNT_PATTERN.matcher(text).find();
    }

    static AmountExtraction extract(String subject, List<String> contentLines) {
        AmountExtraction totalMatch = findLabeledAmount(contentLines, PRIORITY_TOTAL_LABEL, true);
        if (totalMatch.isPresent()) {
            return totalMatch;
        }

        AmountExtraction nominalMatch = findLabeledAmount(contentLines, PRIORITY_AMOUNT_LABEL, false);
        if (nominalMatch.isPresent()) {
            return nominalMatch;
        }

        List<String> candidateLines = new ArrayList<>();
        if (!subject.isBlank() && !NON_AMOUNT_LINE.matcher(subject).find()) {
            candidateLines.add(subject);
        }
        for (String line : contentLines) {
            if (!NON_AMOUNT_LINE.matcher(line).find()) {
                candidateLines.add(line);
            }
        }

        Set<MoneyAmount> uniqueValid = new LinkedHashSet<>();
        boolean sawInvalid = false;
        for (String line : candidateLines) {
            sawInvalid |= collectUnlabeledAmounts(line, uniqueValid);
        }

        if (uniqueValid.size() == 1) {
            return AmountExtraction.found(uniqueValid.iterator().next());
        }
        if (uniqueValid.size() > 1) {
            return AmountExtraction.error("Multiple conflicting monetary amounts found in email");
        }
        if (sawInvalid) {
            return AmountExtraction.error("Extracted monetary amount is invalid or not positive");
        }
        return AmountExtraction.missing();
    }

    static BigDecimal parseMonetaryAmount(String rawNumber) {
        if (rawNumber == null || rawNumber.isBlank()) {
            return null;
        }
        String cleaned = rawNumber.trim();
        if (cleaned.endsWith(",-") || cleaned.endsWith(".-")) {
            cleaned = cleaned.substring(0, cleaned.length() - 2);
        }
        if (cleaned.isEmpty()) {
            return null;
        }

        int dotCount = countChar(cleaned, '.');
        int commaCount = countChar(cleaned, ',');

        String normalized;
        if (dotCount > 0 && commaCount > 0) {
            normalized = normalizeMixedSeparators(cleaned, dotCount, commaCount);
        } else if (dotCount > 0) {
            normalized = normalizeSingleSeparator(cleaned, '.');
        } else if (commaCount > 0) {
            normalized = normalizeSingleSeparator(cleaned, ',');
        } else {
            normalized = isAllDigits(cleaned) ? cleaned : null;
        }

        if (normalized == null) {
            return null;
        }

        try {
            BigDecimal amount = new BigDecimal(normalized);
            if (amount.compareTo(BigDecimal.ZERO) <= 0
                    || amount.compareTo(MAX_AMOUNT) > 0
                    || amount.scale() > 4) {
                return null;
            }
            return amount;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static AmountExtraction findLabeledAmount(List<String> lines, Pattern labelPattern, boolean skipNonAmountLines) {
        for (String line : lines) {
            if (skipNonAmountLines && NON_AMOUNT_LINE.matcher(line).find()) {
                continue;
            }
            Matcher matcher = labelPattern.matcher(line);
            if (!matcher.find()) {
                continue;
            }
            String currency = matcher.group(1) != null
                    ? normalizeCurrency(matcher.group(1))
                    : normalizeCurrency(matcher.group(4));
            String rawNumber = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            if (currency == null || rawNumber == null) {
                continue;
            }
            BigDecimal amount = parseMonetaryAmount(rawNumber);
            if (amount == null) {
                return AmountExtraction.error("Extracted monetary amount is invalid or not positive");
            }
            return AmountExtraction.found(new MoneyAmount(amount, currency));
        }
        return AmountExtraction.missing();
    }

    private static boolean collectUnlabeledAmounts(String line, Set<MoneyAmount> validOut) {
        boolean sawInvalid = false;
        boolean foundPrefix = false;

        Matcher prefixMatcher = PREFIX_AMOUNT_PATTERN.matcher(line);
        while (prefixMatcher.find()) {
            String currency = normalizeCurrency(prefixMatcher.group(1));
            if (currency != null) {
                foundPrefix = true;
                BigDecimal amount = parseMonetaryAmount(prefixMatcher.group(2));
                if (amount == null) {
                    sawInvalid = true;
                } else {
                    validOut.add(new MoneyAmount(amount, currency));
                }
            }
        }

        if (foundPrefix) {
            return sawInvalid;
        }

        Matcher suffixMatcher = SUFFIX_AMOUNT_PATTERN.matcher(line);
        while (suffixMatcher.find()) {
            String currency = normalizeCurrency(suffixMatcher.group(2));
            if (currency != null) {
                BigDecimal amount = parseMonetaryAmount(suffixMatcher.group(1));
                if (amount == null) {
                    sawInvalid = true;
                } else {
                    validOut.add(new MoneyAmount(amount, currency));
                }
            }
        }
        return sawInvalid;
    }

    private static String normalizeMixedSeparators(String value, int dotCount, int commaCount) {
        int lastDot = value.lastIndexOf('.');
        int lastComma = value.lastIndexOf(',');
        boolean commaIsDecimal = lastComma > lastDot;

        if ((commaIsDecimal && commaCount > 1) || (!commaIsDecimal && dotCount > 1)) {
            return null;
        }

        int decimalIdx = commaIsDecimal ? lastComma : lastDot;
        char thousandsSep = commaIsDecimal ? '.' : ',';
        String intPart = value.substring(0, decimalIdx);
        String fracPart = value.substring(decimalIdx + 1);

        if (!isValidGroupedInteger(intPart, thousandsSep) || fracPart.isEmpty() || fracPart.length() > 4 || !isAllDigits(fracPart)) {
            return null;
        }
        return intPart.replace(String.valueOf(thousandsSep), "") + "." + fracPart;
    }

    private static String normalizeSingleSeparator(String value, char separator) {
        String[] parts = value.split(separator == '.' ? "\\." : ",", -1);
        for (String part : parts) {
            if (part.isEmpty() || !isAllDigits(part)) {
                return null;
            }
        }

        if (parts.length == 2) {
            if (parts[1].length() == 3 && parts[0].length() <= 3) {
                return parts[0] + parts[1];
            }
            if (parts[1].length() == 1 || parts[1].length() == 2) {
                return parts[0] + "." + parts[1];
            }
            return null;
        }

        if (parts[0].length() > 3) {
            return null;
        }
        StringBuilder sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].length() != 3) {
                return null;
            }
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    private static boolean isValidGroupedInteger(String intPart, char separator) {
        String[] parts = intPart.split(separator == '.' ? "\\." : ",", -1);
        if (parts.length == 0 || parts[0].isEmpty() || parts[0].length() > 3 || !isAllDigits(parts[0])) {
            return false;
        }
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].length() != 3 || !isAllDigits(parts[i])) {
                return false;
            }
        }
        return true;
    }

    private static String normalizeCurrency(String rawCurrency) {
        if (rawCurrency == null || rawCurrency.isBlank()) {
            return null;
        }
        return switch (rawCurrency.trim().toUpperCase(Locale.ROOT)) {
            case "RP", "RP.", "IDR" -> "IDR";
            case "US$", "$", "USD" -> "USD";
            case "S$", "SGD" -> "SGD";
            case "€", "EUR" -> "EUR";
            case "£", "GBP" -> "GBP";
            case "RM", "MYR" -> "MYR";
            case "¥", "JPY" -> "JPY";
            case "A$", "AUD" -> "AUD";
            default -> null;
        };
    }

    private static int countChar(String s, char target) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == target) {
                count++;
            }
        }
        return count;
    }

    private static boolean isAllDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    record MoneyAmount(BigDecimal amount, String currency) {
        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof MoneyAmount other
                    && Objects.equals(currency, other.currency)
                    && amount.compareTo(other.amount) == 0);
        }

        @Override
        public int hashCode() {
            return Objects.hash(currency, amount.stripTrailingZeros());
        }
    }

    record AmountExtraction(MoneyAmount money, String errorReason) {
        static AmountExtraction found(MoneyAmount money) {
            return new AmountExtraction(money, null);
        }

        static AmountExtraction missing() {
            return new AmountExtraction(null, null);
        }

        static AmountExtraction error(String reason) {
            return new AmountExtraction(null, reason);
        }

        boolean isPresent() {
            return money != null || errorReason != null;
        }
    }
}
