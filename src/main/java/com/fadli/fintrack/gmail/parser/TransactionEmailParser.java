package com.fadli.fintrack.gmail.parser;

import com.fadli.fintrack.gmail.parser.MonetaryAmountExtractor.AmountExtraction;
import com.fadli.fintrack.transaction.entity.TransactionType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TransactionEmailParser {

    public static final ZoneId DEFAULT_TIME_ZONE = ZoneId.of("Asia/Jakarta");

    private static final int MAX_BODY_LENGTH = 20_000;
    private static final int MAX_SUBJECT_LENGTH = 500;
    private static final int MAX_DESCRIPTION_LENGTH = 500;
    private static final int MIN_REFERENCE_LENGTH = 4;
    private static final int MAX_REFERENCE_LENGTH = 100;

    private static final Pattern DISCLAIMER_LINE = Pattern.compile(
            "(?i)(jangan\\s+pernah|waspada\\s+penipuan|hubungi\\s+(?:call\\s+center|halo|kami)|email\\s+ini\\s+dibuat\\s+secara\\s+otomatis|do\\s+not\\s+reply|abaikan\\s+email\\s+ini|disclaimer|jika\\s+anda\\s+tidak\\s+merasa)"
    );
    private static final Pattern REFERENCE_PATTERN = Pattern.compile(
            "(?i)\\b(?:retrieval\\s+reference\\s+number|reference\\s+number|reference\\s+no\\.?|reference\\s+id|nomor\\s+referensi|no\\.?\\s*referensi|no\\.?\\s*ref\\.?|ref\\.?\\s*no\\.?|kode\\s+referensi|transaction\\s+id|id\\s+transaksi|no\\.?\\s*transaksi|trace\\s+no\\.?|rrn|reference)(?:\\s*[:=\\-]\\s*|\\s+)([A-Za-z0-9][A-Za-z0-9/_-]{3,99})\\b"
    );
    private static final Pattern COUNTERPARTY_LINE = Pattern.compile(
            "(?i)^\\s*(?:payment\\s+to|nama\\s+merchant|merchant\\s+name|merchant(?!\\s+(?:location|pan|id|city|category|code)\\b)|toko|nama\\s+penerima|penerima|tujuan\\s+transfer|tujuan|transfer\\s+ke|kepada|nama\\s+pengirim|pengirim|biller|penyedia\\s+jasa|beneficiary|recipient|sender|counterparty)\\s*(?:[:=\\-]\\s*|\\s+)(.+)$"
    );
    private static final Pattern STANDALONE_COUNTERPARTY_LABEL = Pattern.compile(
            "(?i)^\\s*(?:payment\\s+to|nama\\s+merchant|merchant\\s+name|merchant|toko|nama\\s+penerima|penerima|tujuan\\s+transfer|tujuan|nama\\s+pengirim|pengirim|biller|penyedia\\s+jasa|beneficiary|recipient|sender|counterparty)\\s*[:=\\-]?\\s*$"
    );
    private static final Pattern NOTE_LINE = Pattern.compile(
            "(?i)^\\s*(?:berita\\s+transfer|berita|catatan|keterangan|deskripsi|description|remark|note|memo)\\s*(?:[:=\\-]\\s*|\\s+)(.+)$"
    );
    private static final Pattern STANDALONE_NOTE_LABEL = Pattern.compile(
            "(?i)^\\s*(?:berita\\s+transfer|berita|catatan|keterangan|deskripsi|description|remark|note|memo)\\s*[:=\\-]?\\s*$"
    );
    private static final Pattern KNOWN_FIELD_LINE = Pattern.compile(
            "(?i)^\\s*(?:status|tanggal|jam|waktu|date|time|nominal|jumlah|amount|total(?:\\s+(?:pembayaran|transaksi|transfer|bayar|tagihan|biaya|amount|payment|paid|charged)|\\s*[:=\\-])|biaya|no\\.?\\s*ref|nomor\\s+referensi|rrn|reference|merchant\\s+(?:pan|location|id|city|category|code)|customer\\s+pan|pengakuisisi|acquirer|terminal\\s+id|sumber\\s+dana|source\\s+of\\s+funds?|rekening\\s+(?:tujuan|sumber)|transaction\\s+(?:date|time|type|id)|jenis\\s+transaksi|tipe\\s+transaksi|berita|catatan|keterangan|note|remark|memo)\\b"
    );
    private static final Pattern STANDALONE_DATE_TOKEN = Pattern.compile("^\\d{1,4}[/-]\\d{1,2}[/-]\\d{1,4}$");

    private final ZoneId defaultZoneId;

    @Autowired
    public TransactionEmailParser() {
        this(DEFAULT_TIME_ZONE);
    }

    public TransactionEmailParser(ZoneId defaultZoneId) {
        this.defaultZoneId = Objects.requireNonNull(defaultZoneId, "Default time zone must not be null");
    }

    public EmailParseResult parse(RawEmailInput email) {
        if (email == null) {
            return EmailParseResult.notATransaction(null, "Email input is null");
        }

        String messageId = email.messageId();
        String subject = sanitizeBlock(email.subject(), MAX_SUBJECT_LENGTH);
        String body = sanitizeBlock(email.body(), MAX_BODY_LENGTH);

        if (subject.isBlank() && body.isBlank()) {
            return EmailParseResult.notATransaction(messageId, "Email has no readable content");
        }

        List<String> rawLines = splitTrimmedLines(body);
        String bankName = BankNameDetector.detect(email.from(), subject, rawLines);

        if (BcaEmailParser.BANK_NAME.equals(bankName)) {
            return BcaEmailParser.parse(messageId, subject, rawLines, email.receivedAt(), defaultZoneId);
        }
        if (MandiriEmailParser.BANK_NAME.equals(bankName)) {
            return MandiriEmailParser.parse(messageId, subject, rawLines, email.receivedAt(), defaultZoneId);
        }

        return parseWithFooter(
                messageId,
                bankName,
                subject,
                rawLines,
                null,
                email.receivedAt(),
                defaultZoneId
        );
    }

    static EmailParseResult parseWithFooter(
            String messageId,
            String bankName,
            String subject,
            List<String> rawLines,
            Pattern extraFooterPattern,
            Instant receivedAt,
            ZoneId defaultZoneId) {
        List<String> contentLines = filterRelevantLines(rawLines, extraFooterPattern);
        String relevantBody = String.join("\n", contentLines);
        String combinedText = subject.isBlank() ? relevantBody : subject + "\n" + relevantBody;

        String nonTxReason = TransactionClassifier.detectNonTransactionReason(subject, relevantBody, combinedText);
        if (nonTxReason != null) {
            return EmailParseResult.notATransaction(messageId, nonTxReason);
        }

        AmountExtraction amountResult = MonetaryAmountExtractor.extract(subject, contentLines);
        if (amountResult.errorReason() != null) {
            return EmailParseResult.uncertain(messageId, amountResult.errorReason());
        }
        if (amountResult.money() == null) {
            return TransactionClassifier.hasFinancialIndicator(combinedText)
                    ? EmailParseResult.uncertain(messageId, "Email appears financial but no valid monetary amount was found")
                    : EmailParseResult.notATransaction(messageId, "No financial transaction indicators or amount found");
        }

        TransactionType transactionType = TransactionClassifier.classifyType(subject, relevantBody);
        if (transactionType == null) {
            return EmailParseResult.uncertain(messageId, "Unable to determine transaction type (INCOME or EXPENSE)");
        }

        Instant transactionDate = EmailDateExtractor.extract(contentLines, receivedAt, defaultZoneId);
        if (transactionDate == null) {
            return EmailParseResult.uncertain(messageId, "Unable to determine transaction date");
        }

        String counterparty = extractLabeledValue(contentLines, COUNTERPARTY_LINE, STANDALONE_COUNTERPARTY_LABEL);
        String note = extractNote(contentLines);
        String description = formatDescription(subject, counterparty, note);
        String reference = extractReference(contentLines);

        ParsedTransaction parsed = new ParsedTransaction(
                amountResult.money().amount(),
                amountResult.money().currency(),
                transactionType,
                TransactionClassifier.inferCategory(subject, contentLines, transactionType),
                bankName,
                description,
                reference,
                transactionDate
        );
        return EmailParseResult.parsed(messageId, parsed);
    }

    static List<String> filterRelevantLines(List<String> rawLines, Pattern extraFooterPattern) {
        if (rawLines.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>(rawLines.size());
        for (String line : rawLines) {
            if (DISCLAIMER_LINE.matcher(line).find()) {
                continue;
            }
            if (extraFooterPattern != null && extraFooterPattern.matcher(line).find()) {
                continue;
            }
            lines.add(line);
        }
        return lines;
    }

    static String extractLabeledValue(List<String> lines, Pattern inlinePattern, Pattern standaloneLabelPattern) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher inline = inlinePattern.matcher(line);
            if (inline.find()) {
                String value = cleanInlineValue(inline.group(1));
                if (!value.isBlank()) {
                    return value;
                }
            }
            if (standaloneLabelPattern.matcher(line).matches() && i + 1 < lines.size()) {
                String nextLine = cleanInlineValue(lines.get(i + 1));
                if (!nextLine.isBlank()
                        && !KNOWN_FIELD_LINE.matcher(nextLine).find()
                        && !inlinePattern.matcher(nextLine).find()
                        && !standaloneLabelPattern.matcher(nextLine).matches()) {
                    return nextLine;
                }
            }
        }
        return null;
    }

    static String extractNote(List<String> contentLines) {
        return extractLabeledValue(contentLines, NOTE_LINE, STANDALONE_NOTE_LABEL);
    }

    static String formatDescription(String subject, String counterparty, String note) {
        String rawDescription;
        if (counterparty != null && note != null && !counterparty.equalsIgnoreCase(note)) {
            rawDescription = counterparty + " - " + note;
        } else if (counterparty != null) {
            rawDescription = counterparty;
        } else if (note != null) {
            rawDescription = note;
        } else {
            rawDescription = cleanInlineValue(subject);
        }

        if (rawDescription.isBlank()) {
            return "Bank Transaction";
        }
        return rawDescription.length() <= MAX_DESCRIPTION_LENGTH
                ? rawDescription
                : rawDescription.substring(0, MAX_DESCRIPTION_LENGTH).trim();
    }

    static String extractReference(List<String> contentLines) {
        for (String line : contentLines) {
            Matcher matcher = REFERENCE_PATTERN.matcher(line);
            if (!matcher.find()) {
                continue;
            }
            String candidate = matcher.group(1).trim();
            if (isValidReference(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean isValidReference(String candidate) {
        if (candidate.length() < MIN_REFERENCE_LENGTH || candidate.length() > MAX_REFERENCE_LENGTH) {
            return false;
        }
        if (STANDALONE_DATE_TOKEN.matcher(candidate).matches()) {
            return false;
        }
        return candidate.chars().anyMatch(Character::isDigit);
    }

    private static List<String> splitTrimmedLines(String body) {
        if (body.isBlank()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (String rawLine : body.split("\n")) {
            String trimmed = rawLine.trim();
            if (!trimmed.isEmpty()) {
                lines.add(trimmed);
            }
        }
        return lines;
    }

    private static String sanitizeBlock(String input, int maxLength) {
        if (input == null) {
            return "";
        }
        String normalized = input.replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ');
        StringBuilder sb = new StringBuilder(Math.min(normalized.length(), maxLength));
        for (int i = 0; i < normalized.length() && sb.length() < maxLength; i++) {
            char c = normalized.charAt(i);
            if (c == '\n' || c == '\t' || !Character.isISOControl(c)) {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    private static String cleanInlineValue(String value) {
        return value == null ? "" : value.replaceAll("[\\t\\n\\r]+", " ").replaceAll("\\s{2,}", " ").trim();
    }
}
