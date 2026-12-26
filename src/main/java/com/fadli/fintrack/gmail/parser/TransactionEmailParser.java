package com.fadli.fintrack.gmail.parser;

import com.fadli.fintrack.transaction.entity.TransactionType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private static final Pattern DISCLAIMER_LINE = Pattern.compile(
            "(?i)(jangan\\s+pernah|waspada\\s+penipuan|hubungi\\s+(?:call\\s+center|halo|kami)|email\\s+ini\\s+dibuat\\s+secara\\s+otomatis|do\\s+not\\s+reply|abaikan\\s+email\\s+ini|disclaimer|jika\\s+anda\\s+tidak\\s+merasa)"
    );

    private static final Pattern OTP_SUBJECT = Pattern.compile(
            "(?i)\\b(otp|one[-\\s]?time\\s+password|kode\\s+verifikasi|verification\\s+code|kode\\s+keamanan|security\\s+code|login\\s+alert|aktivitas\\s+login|perangkat\\s+baru|reset\\s+password|ubah\\s+password|kata\\s+sandi|kode\\s+akses)\\b"
    );
    private static final Pattern OTP_BODY = Pattern.compile(
            "(?i)(kode\\s+otp\\s+(?:anda|transaksi)|your\\s+(?:otp|one[-\\s]?time\\s+password|verification\\s+code)|kode\\s+verifikasi\\s+anda|masukkan\\s+kode\\s+(?:otp|verifikasi)|gunakan\\s+kode\\s+berikut|\\botp\\s*[:=]\\s*[0-9]{4,8}\\b)"
    );
    private static final Pattern STATEMENT_OR_PROMO_SUBJECT = Pattern.compile(
            "(?i)\\b(e-?statement|monthly\\s+statement|billing\\s+statement|laporan\\s+(?:bulanan|mutasi)|ringkasan\\s+bulanan|pengingat\\s+tagihan|payment\\s+reminder|jatuh\\s+tempo|promo|promosi|penawaran\\s+spesial|newsletter|syarat\\s+dan\\s+ketentuan)\\b"
    );
    private static final Pattern COMPLETED_SUBJECT = Pattern.compile(
            "(?i)\\b(berhasil|sukses|success|successful|completed|diterima|received|paid|terbayar)\\b"
    );
    private static final Pattern FAILED_SUBJECT = Pattern.compile(
            "(?i)\\b(gagal|tidak\\s+berhasil|failed|declined|ditolak|dibatalkan|cancelled|canceled|rejected|unsuccessful|pending|menunggu\\s+pembayaran|expired|kedaluwarsa|reversed)\\b"
    );
    private static final Pattern FAILED_STATUS_LINE = Pattern.compile(
            "(?i)\\bstatus(?:\\s+(?:transaksi|pembayaran|transfer))?\\s*[:=\\-]\\s*(gagal|tidak\\s+berhasil|failed|declined|ditolak|dibatalkan|cancelled|canceled|rejected|unsuccessful|pending|menunggu\\b|expired|kedaluwarsa|reversed)"
    );
    private static final Pattern FAILED_BODY_PHRASE = Pattern.compile(
            "(?i)\\b(transaksi\\s+(?:anda\\s+)?(?:gagal|tidak\\s+berhasil|dibatalkan|ditolak)|pembayaran\\s+(?:anda\\s+)?(?:gagal|tidak\\s+berhasil|dibatalkan|kedaluwarsa)|transfer\\s+(?:anda\\s+)?(?:gagal|tidak\\s+berhasil|dibatalkan)|transaction\\s+(?:failed|declined|cancelled|canceled|rejected|unsuccessful)|payment\\s+(?:failed|declined|cancelled|canceled|pending|expired)|menunggu\\s+pembayaran|belum\\s+dibayar|awaiting\\s+payment)\\b"
    );
    private static final Pattern FINANCIAL_INDICATOR = Pattern.compile(
            "(?i)\\b(transaksi|transaction|pembayaran|payment|transfer|debet|debit|kredit|credit|qris|pembelian|purchase|dana\\s+masuk|dana\\s+keluar|nominal|jumlah\\s+transfer|virtual\\s+account|mutasi|tarik\\s+tunai|withdrawal|deposit|setoran|refund|pengembalian\\s+dana|tagihan|top\\s*up|bank|rekening|account|saldo|balance)\\b"
    );

    private static final Pattern CREDIT_CARD_NEUTRALIZER = Pattern.compile("(?i)\\b(kartu\\s+kredit|credit\\s+card)\\b");
    private static final Pattern EXPLICIT_INCOME = Pattern.compile(
            "(?i)\\b(?:jenis|tipe|type)(?:\\s+transaksi)?\\s*[:=\\-]\\s*(kredit|credit|masuk|income|dana\\s+masuk|transfer\\s+masuk|setoran|deposit)\\b"
    );
    private static final Pattern EXPLICIT_EXPENSE = Pattern.compile(
            "(?i)\\b(?:jenis|tipe|type)(?:\\s+transaksi)?\\s*[:=\\-]\\s*(debet|debit|keluar|expense|pembayaran|pembelian|transfer\\s+keluar|penarikan|tarik\\s+tunai|qris)\\b"
    );
    private static final Pattern STRONG_INCOME = Pattern.compile(
            "(?i)\\b(dana\\s+masuk|uang\\s+masuk|transfer\\s+masuk|pemasukan|anda\\s+menerima|telah\\s+menerima|menerima\\s+(?:dana|transfer|pembayaran)|diterima\\s+dari|masuk\\s+ke\\s+rekening|kredit\\s+rekening|rekening\\s+dikredit|setor\\s+tunai|setoran\\s+tunai|pengembalian\\s+dana|incoming\\s+transfer|money\\s+received|payment\\s+received|you\\s+received|credited\\s+to|has\\s+been\\s+credited|deposit\\s+received|deposited|refund\\s+(?:received|credited|diterima|berhasil)|cashback\\s+(?:credited|diterima))\\b"
    );
    private static final Pattern STRONG_EXPENSE = Pattern.compile(
            "(?i)\\b(pembayaran|pembelian|transfer\\s+keluar|dana\\s+keluar|uang\\s+keluar|penarikan|tarik\\s+tunai|belanja|qris|auto\\s*debet|auto\\s*debit|debet\\s+rekening|rekening\\s+didebet|terdebet|telah\\s+didebet|berhasil\\s+(?:dibayar|dikirim)|transfer\\s+ke|dikirim\\s+ke|bayar\\s+ke|payment|purchase|paid\\s+(?:to|at)|debited|withdrawn|withdrawal|outgoing\\s+transfer|transferred\\s+to|sent\\s+to|charged|bill\\s+payment)\\b"
    );
    private static final Pattern REFUND_KEYWORD = Pattern.compile("(?i)\\b(pengembalian\\s+dana|refund)\\b");
    private static final Pattern SECONDARY_INCOME = Pattern.compile(
            "(?i)\\b(kredit|credit|gaji|salary|payroll|bunga\\s+tabungan|dividen|dividend|diterima|received)\\b"
    );
    private static final Pattern SECONDARY_EXPENSE = Pattern.compile(
            "(?i)\\b(debet|debit|merchant|biller|rekening\\s+tujuan|penerima|recipient|beneficiary|top\\s*-?\\s*up|isi\\s+saldo|bayar|paid|tagihan)\\b"
    );

    private static final Pattern DATE_LABEL_LINE = Pattern.compile(
            "(?i)\\b(tanggal\\s*(?:&|dan)?\\s*waktu|tanggal\\s+transaksi|waktu\\s+transaksi|tanggal|waktu|transaction\\s+date|date\\s*/?\\s*time|date)\\b"
    );
    private static final Pattern NON_TRANSACTION_DATE_LINE = Pattern.compile(
            "(?i)\\b(jatuh\\s+tempo|due\\s+date|berlaku\\s+(?:hingga|sampai)|valid\\s+until|expired|kadaluwarsa|kedaluwarsa)\\b"
    );
    private static final Pattern ISO_OFFSET_DATETIME = Pattern.compile(
            "\\b(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(?::\\d{2})?(?:\\.\\d{1,9})?(?:Z|[+-]\\d{2}:?\\d{2}))\\b"
    );
    private static final String TIME_AND_ZONE =
            "(?:(?:[,\\s]+(?:pukul|jam|at)?\\s*|T)(\\d{1,2})[:.](\\d{2})(?:[:.](\\d{2}))?\\s*(WIB|WITA|WIT|UTC|GMT|Z|[+-]\\d{2}:?\\d{2})?)?";
    private static final String MONTH_NAMES =
            "(Januari|Jan|Februari|Pebruari|Feb|Peb|Maret|Mar|April|Apr|Mei|May|Juni|Jun|Juli|Jul|Agustus|Agu|Agt|Aug|September|Sept|Sep|Oktober|Okt|Oct|November|Nopember|Nov|Nop|Desember|December|Des|Dec|January|February|March|June|July|August|October)";

    private static final Pattern YMD_DATE = Pattern.compile("\\b(\\d{4})[/-](\\d{1,2})[/-](\\d{1,2})" + TIME_AND_ZONE + "(?![0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern DMY_NUMERIC_DATE = Pattern.compile("\\b(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4})" + TIME_AND_ZONE + "(?![0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern DMY_NAMED_DATE = Pattern.compile("\\b(\\d{1,2})[\\s-]+?" + MONTH_NAMES + "[\\s-]+?(\\d{4})" + TIME_AND_ZONE + "(?![0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern MDY_NAMED_DATE = Pattern.compile("\\b" + MONTH_NAMES + "\\s+(\\d{1,2}),?\\s+(\\d{4})" + TIME_AND_ZONE + "(?![0-9])", Pattern.CASE_INSENSITIVE);

    private static final Pattern REFERENCE_PATTERN = Pattern.compile(
            "(?i)\\b(?:retrieval\\s+reference\\s+number|reference\\s+number|reference\\s+no\\.?|reference\\s+id|nomor\\s+referensi|no\\.?\\s*referensi|no\\.?\\s*ref\\.?|ref\\.?\\s*no\\.?|kode\\s+referensi|transaction\\s+id|id\\s+transaksi|no\\.?\\s*transaksi|trace\\s+no\\.?|rrn|reference)(?:\\s*[:=\\-]\\s*|\\s+)([A-Za-z0-9][A-Za-z0-9/_-]{3,99})\\b"
    );
    private static final Pattern COUNTERPARTY_LINE = Pattern.compile(
            "(?i)^\\s*(?:nama\\s+merchant|merchant|toko|nama\\s+penerima|penerima|tujuan\\s+transfer|tujuan|transfer\\s+ke|kepada|nama\\s+pengirim|pengirim|biller|penyedia\\s+jasa|beneficiary|recipient|sender|counterparty)\\s*(?:[:=\\-]\\s*|\\s+)(.+)$"
    );
    private static final Pattern NOTE_LINE = Pattern.compile(
            "(?i)^\\s*(?:berita\\s+transfer|berita|catatan|keterangan|deskripsi|description|remark|note|memo)\\s*(?:[:=\\-]\\s*|\\s+)(.+)$"
    );
    private static final Pattern STANDALONE_DATE_TOKEN = Pattern.compile("^\\d{1,4}[/-]\\d{1,2}[/-]\\d{1,4}$");

    private static final Pattern CATEGORY_SAVINGS = Pattern.compile("(?i)\\b(tabungan|kantong\\s+nabung|deposito|reksadana|investasi|savings?)\\b");
    private static final Pattern CATEGORY_SALARY = Pattern.compile("(?i)\\b(gaji|payroll|salary)\\b");
    private static final Pattern CATEGORY_REFUND = Pattern.compile("(?i)\\b(refund|pengembalian\\s+dana|cashback)\\b");
    private static final Pattern CATEGORY_BILL = Pattern.compile("(?i)\\b(pln|listrik|pdam|bpjs|indihome|telkom|pulsa|paket\\s+data|tagihan|pajak|bill\\s+payment|electricity|internet)\\b");
    private static final Pattern CATEGORY_TOPUP = Pattern.compile("(?i)\\b(top\\s*-?\\s*up|isi\\s+saldo|gopay|ovo|shopeepay|linkaja|flazz|e-?money|e-?wallet|saldo\\s+dana|dompet\\s+dana)\\b");
    private static final Pattern CATEGORY_QRIS = Pattern.compile("(?i)\\bqris\\b");
    private static final Pattern CATEGORY_TRANSFER = Pattern.compile("(?i)\\b(transfer|bi-?fast|rtgs|virtual\\s+account)\\b");
    private static final Pattern CATEGORY_PAYMENT = Pattern.compile("(?i)\\b(pembayaran|payment|purchase|pembelian|merchant|kartu\\s+kredit|credit\\s+card)\\b");

    private static final Map<String, Integer> MONTH_LOOKUP = Map.ofEntries(
            Map.entry("jan", 1), Map.entry("januari", 1), Map.entry("january", 1),
            Map.entry("feb", 2), Map.entry("peb", 2), Map.entry("februari", 2), Map.entry("pebruari", 2), Map.entry("february", 2),
            Map.entry("mar", 3), Map.entry("maret", 3), Map.entry("march", 3),
            Map.entry("apr", 4), Map.entry("april", 4),
            Map.entry("mei", 5), Map.entry("may", 5),
            Map.entry("jun", 6), Map.entry("juni", 6), Map.entry("june", 6),
            Map.entry("jul", 7), Map.entry("juli", 7), Map.entry("july", 7),
            Map.entry("agu", 8), Map.entry("agt", 8), Map.entry("aug", 8), Map.entry("agustus", 8), Map.entry("august", 8),
            Map.entry("sep", 9), Map.entry("sept", 9), Map.entry("september", 9),
            Map.entry("okt", 10), Map.entry("oct", 10), Map.entry("oktober", 10), Map.entry("october", 10),
            Map.entry("nov", 11), Map.entry("nop", 11), Map.entry("november", 11), Map.entry("nopember", 11),
            Map.entry("des", 12), Map.entry("dec", 12), Map.entry("desember", 12), Map.entry("december", 12)
    );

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

        List<String> contentLines = extractRelevantLines(body);
        String relevantBody = String.join("\n", contentLines);
        String combinedText = subject.isBlank() ? relevantBody : subject + "\n" + relevantBody;

        String nonTxReason = detectNonTransactionReason(subject, relevantBody, combinedText);
        if (nonTxReason != null) {
            return EmailParseResult.notATransaction(messageId, nonTxReason);
        }

        AmountExtraction amountResult = extractAmount(subject, contentLines);
        if (amountResult.errorReason() != null) {
            return EmailParseResult.uncertain(messageId, amountResult.errorReason());
        }
        if (amountResult.money() == null) {
            return FINANCIAL_INDICATOR.matcher(combinedText).find()
                    ? EmailParseResult.uncertain(messageId, "Email appears financial but no valid monetary amount was found")
                    : EmailParseResult.notATransaction(messageId, "No financial transaction indicators or amount found");
        }

        TransactionType transactionType = classifyTransactionType(subject, relevantBody);
        if (transactionType == null) {
            return EmailParseResult.uncertain(messageId, "Unable to determine transaction type (INCOME or EXPENSE)");
        }

        Instant transactionDate = extractTransactionDate(contentLines, email.receivedAt());
        if (transactionDate == null) {
            return EmailParseResult.uncertain(messageId, "Unable to determine transaction date");
        }

        ParsedTransaction parsed = new ParsedTransaction(
                amountResult.money().amount(),
                amountResult.money().currency(),
                transactionType,
                inferCategory(combinedText, transactionType),
                extractDescription(subject, contentLines),
                extractReference(contentLines),
                transactionDate
        );
        return EmailParseResult.parsed(messageId, parsed);
    }

    private String detectNonTransactionReason(String subject, String relevantBody, String combinedText) {
        if (OTP_SUBJECT.matcher(subject).find() || OTP_BODY.matcher(relevantBody).find()) {
            return "Email is an OTP or security alert, not a transaction";
        }
        if (FAILED_SUBJECT.matcher(subject).find()
                || FAILED_STATUS_LINE.matcher(relevantBody).find()
                || FAILED_BODY_PHRASE.matcher(relevantBody).find()) {
            return "Transaction is not completed (failed, pending, cancelled, or declined)";
        }
        if (STATEMENT_OR_PROMO_SUBJECT.matcher(subject).find() && !COMPLETED_SUBJECT.matcher(subject).find()) {
            return "Email is a statement, reminder, or promotional message";
        }
        if (!FINANCIAL_INDICATOR.matcher(combinedText).find()
                && !PREFIX_AMOUNT_PATTERN.matcher(combinedText).find()
                && !SUFFIX_AMOUNT_PATTERN.matcher(combinedText).find()) {
            return "No financial transaction indicators found";
        }
        return null;
    }

    private AmountExtraction extractAmount(String subject, List<String> contentLines) {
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

    private AmountExtraction findLabeledAmount(List<String> lines, Pattern labelPattern, boolean skipNonAmountLines) {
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

    private boolean collectUnlabeledAmounts(String line, Set<MoneyAmount> validOut) {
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

    private TransactionType classifyTransactionType(String subject, String relevantBody) {
        String combined = CREDIT_CARD_NEUTRALIZER.matcher(subject + "\n" + relevantBody).replaceAll("card_payment");

        TransactionType explicit = resolveDirection(EXPLICIT_INCOME.matcher(combined).find(), EXPLICIT_EXPENSE.matcher(combined).find(), false);
        if (explicit != null) {
            return explicit;
        }

        boolean strongIn = STRONG_INCOME.matcher(combined).find();
        boolean strongOut = STRONG_EXPENSE.matcher(combined).find();
        if (strongIn || strongOut) {
            return resolveDirection(strongIn, strongOut, REFUND_KEYWORD.matcher(combined).find());
        }

        return resolveDirection(SECONDARY_INCOME.matcher(combined).find(), SECONDARY_EXPENSE.matcher(combined).find(), false);
    }

    private static TransactionType resolveDirection(boolean income, boolean expense, boolean isRefund) {
        if (income && !expense) {
            return TransactionType.INCOME;
        }
        if (expense && !income) {
            return TransactionType.EXPENSE;
        }
        if (income && expense && isRefund) {
            return TransactionType.INCOME;
        }
        return null;
    }

    private Instant extractTransactionDate(List<String> contentLines, Instant fallbackReceivedAt) {
        for (String line : contentLines) {
            if (!NON_TRANSACTION_DATE_LINE.matcher(line).find() && DATE_LABEL_LINE.matcher(line).find()) {
                Instant parsed = parseDateFromLine(line);
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        for (String line : contentLines) {
            if (!NON_TRANSACTION_DATE_LINE.matcher(line).find()) {
                Instant parsed = parseDateFromLine(line);
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return fallbackReceivedAt;
    }

    private Instant parseDateFromLine(String line) {
        Matcher iso = ISO_OFFSET_DATETIME.matcher(line);
        if (iso.find()) {
            try {
                return OffsetDateTime.parse(iso.group(1)).toInstant();
            } catch (DateTimeException ignored) {
                // Fall through to other formats
            }
        }

        Matcher ymd = YMD_DATE.matcher(line);
        if (ymd.find()) {
            Instant parsed = buildInstant(Integer.parseInt(ymd.group(1)), Integer.parseInt(ymd.group(2)), Integer.parseInt(ymd.group(3)), ymd);
            if (parsed != null) {
                return parsed;
            }
        }

        Matcher dmyNamed = DMY_NAMED_DATE.matcher(line);
        if (dmyNamed.find()) {
            Integer month = MONTH_LOOKUP.get(dmyNamed.group(2).toLowerCase(Locale.ROOT));
            if (month != null) {
                Instant parsed = buildInstant(Integer.parseInt(dmyNamed.group(3)), month, Integer.parseInt(dmyNamed.group(1)), dmyNamed);
                if (parsed != null) {
                    return parsed;
                }
            }
        }

        Matcher mdyNamed = MDY_NAMED_DATE.matcher(line);
        if (mdyNamed.find()) {
            Integer month = MONTH_LOOKUP.get(mdyNamed.group(1).toLowerCase(Locale.ROOT));
            if (month != null) {
                Instant parsed = buildInstant(Integer.parseInt(mdyNamed.group(3)), month, Integer.parseInt(mdyNamed.group(2)), mdyNamed);
                if (parsed != null) {
                    return parsed;
                }
            }
        }

        Matcher dmyNumeric = DMY_NUMERIC_DATE.matcher(line);
        if (dmyNumeric.find()) {
            return buildInstant(Integer.parseInt(dmyNumeric.group(3)), Integer.parseInt(dmyNumeric.group(2)), Integer.parseInt(dmyNumeric.group(1)), dmyNumeric);
        }

        return null;
    }

    private Instant buildInstant(int year, int month, int day, Matcher matcher) {
        if (year < 2000 || year > 2100) {
            return null;
        }
        try {
            LocalDate date = LocalDate.of(year, month, day);
            LocalTime time = LocalTime.MIDNIGHT;
            if (matcher.group(4) != null && matcher.group(5) != null) {
                int second = matcher.group(6) != null ? Integer.parseInt(matcher.group(6)) : 0;
                time = LocalTime.of(Integer.parseInt(matcher.group(4)), Integer.parseInt(matcher.group(5)), second);
            }
            return ZonedDateTime.of(date, time, resolveZone(matcher.group(7))).toInstant();
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private ZoneId resolveZone(String zoneToken) {
        if (zoneToken == null || zoneToken.isBlank()) {
            return defaultZoneId;
        }
        return switch (zoneToken.trim().toUpperCase(Locale.ROOT)) {
            case "WIB" -> ZoneId.of("Asia/Jakarta");
            case "WITA" -> ZoneId.of("Asia/Makassar");
            case "WIT" -> ZoneId.of("Asia/Jayapura");
            case "UTC", "GMT", "Z" -> ZoneOffset.UTC;
            default -> ZoneOffset.of(zoneToken.trim().toUpperCase(Locale.ROOT));
        };
    }

    private String extractReference(List<String> contentLines) {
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

    private String extractDescription(String subject, List<String> contentLines) {
        String counterparty = findFirstGroup(contentLines, COUNTERPARTY_LINE);
        String note = findFirstGroup(contentLines, NOTE_LINE);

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

    private static String findFirstGroup(List<String> lines, Pattern pattern) {
        for (String line : lines) {
            Matcher m = pattern.matcher(line);
            if (m.find()) {
                String value = cleanInlineValue(m.group(1));
                if (!value.isBlank()) {
                    return value;
                }
            }
        }
        return null;
    }

    private String inferCategory(String combinedText, TransactionType type) {
        if (CATEGORY_SAVINGS.matcher(combinedText).find()) {
            return "SAVINGS";
        }
        if (type == TransactionType.INCOME && CATEGORY_SALARY.matcher(combinedText).find()) {
            return "SALARY";
        }
        if (type == TransactionType.INCOME && CATEGORY_REFUND.matcher(combinedText).find()) {
            return "REFUND";
        }
        if (CATEGORY_BILL.matcher(combinedText).find()) {
            return "BILL_PAYMENT";
        }
        if (CATEGORY_TOPUP.matcher(combinedText).find()) {
            return "TOP_UP";
        }
        if (CATEGORY_QRIS.matcher(combinedText).find()) {
            return "QRIS";
        }
        if (CATEGORY_TRANSFER.matcher(combinedText).find()) {
            return "TRANSFER";
        }
        if (CATEGORY_PAYMENT.matcher(combinedText).find()) {
            return "PAYMENT";
        }
        return null;
    }

    private static List<String> extractRelevantLines(String body) {
        if (body.isBlank()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (String rawLine : body.split("\n")) {
            String trimmed = rawLine.trim();
            if (!trimmed.isEmpty() && !DISCLAIMER_LINE.matcher(trimmed).find()) {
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

    private record MoneyAmount(BigDecimal amount, String currency) {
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

    private record AmountExtraction(MoneyAmount money, String errorReason) {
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
