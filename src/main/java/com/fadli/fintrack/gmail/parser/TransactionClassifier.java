package com.fadli.fintrack.gmail.parser;

import com.fadli.fintrack.transaction.entity.TransactionType;

import java.util.List;
import java.util.regex.Pattern;

final class TransactionClassifier {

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

    private static final Pattern NON_CATEGORY_METADATA_LINE = Pattern.compile(
            "(?i)^\\s*(?:acquirer|pengakuisisi|sumber\\s+dana|source\\s+of\\s+funds?|rekening\\s+sumber|dari\\s+rekening|merchant\\s+(?:pan|location|id|city|category|code)|customer\\s+pan|terminal\\s+id)\\b"
    );
    private static final Pattern STANDALONE_SINGLE_VALUE_METADATA_LABEL = Pattern.compile(
            "(?i)^\\s*(?:acquirer|pengakuisisi)\\s*[:=\\-]?\\s*$"
    );
    private static final Pattern STANDALONE_SOURCE_FUND_LABEL = Pattern.compile(
            "(?i)^\\s*(?:sumber\\s+dana|source\\s+of\\s+funds?|rekening\\s+sumber)\\s*[:=\\-]?\\s*$"
    );
    private static final Pattern MASKED_ACCOUNT_LINE = Pattern.compile("^[\\d*xX\\s-]+$");
    private static final Pattern TRANSACTION_FIELD_START = Pattern.compile(
            "(?i)^\\s*(?:status|tanggal|jam|waktu|nominal|jumlah|total|penerima|nama\\s+penerima|pengirim|tujuan|merchant|penyedia\\s+jasa|biller|payment\\s+to|jenis|tipe|transaction|no\\.?\\s*ref|rrn|reference|berita|catatan|keterangan)\\b"
    );

    private static final Pattern CATEGORY_SAVINGS = Pattern.compile("(?i)\\b(tabungan|kantong\\s+nabung|deposito|reksadana|investasi|savings?)\\b");
    private static final Pattern CATEGORY_SALARY = Pattern.compile("(?i)\\b(gaji|payroll|salary)\\b");
    private static final Pattern CATEGORY_REFUND = Pattern.compile("(?i)\\b(refund|pengembalian\\s+dana|cashback)\\b");
    private static final Pattern CATEGORY_BILL = Pattern.compile(
            "(?i)\\b(pln|listrik|pdam|bpjs|indihome|biznet|myrepublic|first\\s+media|telkom|telkomsel|indosat|xl\\s+axiata|smartfren|pulsa|paket\\s+data|paket\\s+internet|tagihan\\s+(?:listrik|air|internet|telepon|tv|pasca\\s*bayar|pascabayar|pln|pdam|bpjs|pbb)|pbb|pajak\\s+(?:bumi|kendaraan|daerah|penghasilan)|bill\\s+payment|electricity|internet\\s+(?:bill|package|subscription))\\b"
    );
    private static final Pattern CATEGORY_TOPUP = Pattern.compile("(?i)\\b(top\\s*-?\\s*up|isi\\s+saldo|gopay|ovo|shopeepay|linkaja|flazz|e-?money|e-?wallet|saldo\\s+dana|dompet\\s+dana)\\b");
    private static final Pattern CATEGORY_QRIS = Pattern.compile("(?i)\\bqris\\b");
    private static final Pattern CATEGORY_TRANSFER = Pattern.compile("(?i)\\b(transfer|bi-?fast|rtgs|virtual\\s+account)\\b");
    private static final Pattern CATEGORY_PAYMENT = Pattern.compile("(?i)\\b(pembayaran|payment|purchase|pembelian|merchant|kartu\\s+kredit|credit\\s+card)\\b");

    private TransactionClassifier() {
    }

    static String detectNonTransactionReason(String subject, String relevantBody, String combinedText) {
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
        if (!hasFinancialIndicator(combinedText) && !MonetaryAmountExtractor.containsAmountToken(combinedText)) {
            return "No financial transaction indicators found";
        }
        return null;
    }

    static boolean hasFinancialIndicator(String text) {
        return FINANCIAL_INDICATOR.matcher(text).find();
    }

    static TransactionType classifyType(String subject, String relevantBody) {
        String combined = CREDIT_CARD_NEUTRALIZER.matcher(subject + "\n" + relevantBody).replaceAll("card_payment");

        TransactionType explicit = resolveDirection(
                EXPLICIT_INCOME.matcher(combined).find(),
                EXPLICIT_EXPENSE.matcher(combined).find(),
                false
        );
        if (explicit != null) {
            return explicit;
        }

        boolean strongIn = STRONG_INCOME.matcher(combined).find();
        boolean strongOut = STRONG_EXPENSE.matcher(combined).find();
        if (strongIn || strongOut) {
            return resolveDirection(strongIn, strongOut, REFUND_KEYWORD.matcher(combined).find());
        }

        return resolveDirection(
                SECONDARY_INCOME.matcher(combined).find(),
                SECONDARY_EXPENSE.matcher(combined).find(),
                false
        );
    }

    static String inferCategory(String subject, List<String> contentLines, TransactionType type) {
        String categoryText = buildCategoryText(subject, contentLines);
        if (CATEGORY_SAVINGS.matcher(categoryText).find()) {
            return "SAVINGS";
        }
        if (type == TransactionType.INCOME && CATEGORY_SALARY.matcher(categoryText).find()) {
            return "SALARY";
        }
        if (type == TransactionType.INCOME && CATEGORY_REFUND.matcher(categoryText).find()) {
            return "REFUND";
        }
        if (CATEGORY_BILL.matcher(categoryText).find()) {
            return "BILL_PAYMENT";
        }
        if (CATEGORY_TOPUP.matcher(categoryText).find()) {
            return "TOP_UP";
        }
        if (CATEGORY_QRIS.matcher(categoryText).find()) {
            return "QRIS";
        }
        if (CATEGORY_TRANSFER.matcher(categoryText).find()) {
            return "TRANSFER";
        }
        if (CATEGORY_PAYMENT.matcher(categoryText).find()) {
            return "PAYMENT";
        }
        return null;
    }

    private static String buildCategoryText(String subject, List<String> contentLines) {
        StringBuilder sb = new StringBuilder();
        if (subject != null && !subject.isBlank()) {
            sb.append(subject).append('\n');
        }
        if (contentLines != null) {
            boolean skipNextValueLine = false;
            boolean checkSecondSourceLine = false;
            for (String line : contentLines) {
                if (skipNextValueLine) {
                    skipNextValueLine = false;
                    if (!TRANSACTION_FIELD_START.matcher(line).find()) {
                        checkSecondSourceLine = checkSecondSourceLine && MASKED_ACCOUNT_LINE.matcher(line).matches();
                        continue;
                    }
                    checkSecondSourceLine = false;
                } else if (checkSecondSourceLine) {
                    checkSecondSourceLine = false;
                    if (!TRANSACTION_FIELD_START.matcher(line).find()) {
                        continue;
                    }
                }

                if (STANDALONE_SOURCE_FUND_LABEL.matcher(line).matches()) {
                    skipNextValueLine = true;
                    checkSecondSourceLine = true;
                    continue;
                }
                if (STANDALONE_SINGLE_VALUE_METADATA_LABEL.matcher(line).matches()) {
                    skipNextValueLine = true;
                    checkSecondSourceLine = false;
                    continue;
                }
                if (NON_CATEGORY_METADATA_LINE.matcher(line).find()) {
                    continue;
                }
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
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
}
