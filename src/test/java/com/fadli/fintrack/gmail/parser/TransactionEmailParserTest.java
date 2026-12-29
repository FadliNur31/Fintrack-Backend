package com.fadli.fintrack.gmail.parser;

import com.fadli.fintrack.transaction.entity.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionEmailParserTest {

    private TransactionEmailParser parser;

    @BeforeEach
    void setUp() {
        parser = new TransactionEmailParser(ZoneId.of("Asia/Jakarta"));
    }

    @Test
    void parsesBcaOutgoingTransferWithUsFormattedAmountAndSecurityFooter() {
        RawEmailInput email = new RawEmailInput(
                "msg-bca-1",
                "bca@bca.co.id",
                "Notifikasi Transaksi",
                """
                Status : Berhasil
                Tanggal Transaksi : 26 Dec 2026 14:30:05 WIB
                Jenis Transaksi : Transfer ke Rekening BCA
                Rekening Tujuan : 1234567890
                Nama Penerima : BUDI SANTOSO
                Nominal : IDR 150,000.00
                Biaya Admin : IDR 0.00
                Berita : Makan siang
                No. Referensi : 20261226BCA998811
                Waspada penipuan! Jangan pernah membagikan kode OTP atau PIN Anda kepada siapa pun.
                """,
                Instant.parse("2026-12-26T07:31:00Z")
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.messageId()).isEqualTo("msg-bca-1");
        assertThat(result.reason()).isNull();

        ParsedTransaction tx = result.transaction();
        assertThat(tx).isNotNull();
        assertThat(tx.amount()).isEqualByComparingTo("150000.00");
        assertThat(tx.currency()).isEqualTo("IDR");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(tx.category()).isEqualTo("TRANSFER");
        assertThat(tx.bankName()).isEqualTo("BCA");
        assertThat(tx.description()).isEqualTo("BUDI SANTOSO - Makan siang");
        assertThat(tx.externalReference()).isEqualTo("20261226BCA998811");
        assertThat(tx.transactionDate()).isEqualTo(Instant.parse("2026-12-26T07:30:05Z"));
    }

    @Test
    void prioritizesTotalPembayaranOverNominalAdminFeeAndBalance() {
        RawEmailInput email = new RawEmailInput(
                "msg-mandiri-1",
                "notifikasi@bankmandiri.co.id",
                "Transfer BI-FAST Berhasil",
                """
                Status: Berhasil
                Tanggal & Waktu: 13 Desember 2026, pukul 10.15 WIB
                Penerima: SITI AMINAH
                Nominal Transfer: Rp 150.000,00
                Biaya Admin: Rp 2.500,00
                Total Pembayaran: Rp 152.500,00
                Sisa Saldo: Rp 5.000.000,00
                Nomor Referensi: MDR-20261213-8821
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        ParsedTransaction tx = result.transaction();
        assertThat(tx.amount()).isEqualByComparingTo("152500.00");
        assertThat(tx.currency()).isEqualTo("IDR");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(tx.category()).isEqualTo("TRANSFER");
        assertThat(tx.bankName()).isEqualTo("Mandiri");
        assertThat(tx.description()).isEqualTo("SITI AMINAH");
        assertThat(tx.externalReference()).isEqualTo("MDR-20261213-8821");
        assertThat(tx.transactionDate()).isEqualTo(
                ZonedDateTime.of(2026, 12, 13, 10, 15, 0, 0, ZoneId.of("Asia/Jakarta")).toInstant()
        );
    }

    @Test
    void parsesIncomingSalaryTransferWithWitaTimezone() {
        RawEmailInput email = new RawEmailInput(
                "msg-income-1",
                "alerts@bni.co.id",
                "Dana Masuk ke Rekening Anda",
                """
                Status: Berhasil
                Tanggal Transaksi: 25 Agu 2026 09:00:00 WITA
                Pengirim: PT MAJU JAYA
                Nominal: Rp 7.500.000,-
                Keterangan: Gaji Agustus
                No. Ref: BNI202608250042
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        ParsedTransaction tx = result.transaction();
        assertThat(tx.amount()).isEqualByComparingTo("7500000");
        assertThat(tx.currency()).isEqualTo("IDR");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.INCOME);
        assertThat(tx.category()).isEqualTo("SALARY");
        assertThat(tx.bankName()).isEqualTo("BNI");
        assertThat(tx.description()).isEqualTo("PT MAJU JAYA - Gaji Agustus");
        assertThat(tx.externalReference()).isEqualTo("BNI202608250042");
        assertThat(tx.transactionDate()).isEqualTo(Instant.parse("2026-08-25T01:00:00Z"));
    }

    @Test
    void parsesQrisPaymentRenderedFromHtmlTableWithoutColons() {
        RawEmailInput email = new RawEmailInput(
                "msg-qris-1",
                "noreply@seabank.co.id",
                "Pembayaran QRIS Berhasil",
                """
                Merchant Kopi Kenangan
                Nominal Rp 35.000
                Tanggal Transaksi 26/12/2026 11:20 WIB
                RRN 001122334455
                """,
                Instant.parse("2026-12-26T04:21:00Z")
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        ParsedTransaction tx = result.transaction();
        assertThat(tx.amount()).isEqualByComparingTo("35000");
        assertThat(tx.currency()).isEqualTo("IDR");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(tx.category()).isEqualTo("QRIS");
        assertThat(tx.bankName()).isEqualTo("SeaBank");
        assertThat(tx.description()).isEqualTo("Kopi Kenangan");
        assertThat(tx.externalReference()).isEqualTo("001122334455");
        assertThat(tx.transactionDate()).isEqualTo(Instant.parse("2026-12-26T04:20:00Z"));
    }

    @Test
    void parsesCreditCardPurchaseAsExpenseNotIncome() {
        RawEmailInput email = new RawEmailInput(
                "msg-cc-1",
                "alerts@cimbniaga.co.id",
                "Notifikasi Transaksi Kartu Kredit",
                """
                Merchant: TOKOPEDIA
                Jumlah Transaksi: Rp 325.000
                Tanggal: 26-12-2026 19:45 WIB
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(result.transaction().amount()).isEqualByComparingTo("325000");
        assertThat(result.transaction().category()).isEqualTo("PAYMENT");
        assertThat(result.transaction().bankName()).isEqualTo("CIMB Niaga");
    }

    @Test
    void parsesSavingsCategoryTransfer() {
        RawEmailInput email = new RawEmailInput(
                "msg-savings-1",
                "noreply@jago.com",
                "Transfer ke Kantong Nabung Berhasil",
                """
                Tujuan: Kantong Nabung Dana Darurat
                Nominal: Rp 1.000.000
                Tanggal Transaksi: 2026-12-26 08:00:00 +07:00
                Transaction ID: JAGO2026122601
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().category()).isEqualTo("SAVINGS");
        assertThat(result.transaction().bankName()).isEqualTo("Jago");
        assertThat(result.transaction().transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(result.transaction().amount()).isEqualByComparingTo("1000000");
        assertThat(result.transaction().transactionDate()).isEqualTo(Instant.parse("2026-12-26T01:00:00Z"));
    }

    @Test
    void parsesInternationalUsdEmailWithIsoTimestampAndRefundAsIncome() {
        RawEmailInput email = new RawEmailInput(
                "msg-usd-1",
                "alerts@globalbank.example.com",
                "Payment Refund Credited",
                """
                Merchant: Cloud Services Inc
                Amount: USD 49.95
                Date: 2026-12-26T15:10:00Z
                Reference Number: REF-99887766
                Your payment refund has been credited to your account.
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        ParsedTransaction tx = result.transaction();
        assertThat(tx.amount()).isEqualByComparingTo("49.95");
        assertThat(tx.currency()).isEqualTo("USD");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.INCOME);
        assertThat(tx.category()).isEqualTo("REFUND");
        assertThat(tx.bankName()).isNull();
        assertThat(tx.externalReference()).isEqualTo("REF-99887766");
        assertThat(tx.transactionDate()).isEqualTo(Instant.parse("2026-12-26T15:10:00Z"));
    }

    @Test
    void usesFallbackReceivedAtWhenEmailHasNoBodyDate() {
        Instant receivedAt = Instant.parse("2026-12-26T06:00:00Z");
        RawEmailInput email = new RawEmailInput(
                "msg-nodate-1",
                "alerts@bank.example.id",
                "Pembayaran Berhasil",
                "Pembayaran di Warung Kopi berhasil sebesar Rp 25.000.",
                receivedAt
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().amount()).isEqualByComparingTo("25000");
        assertThat(result.transaction().transactionDate()).isEqualTo(receivedAt);
    }

    @Test
    void parsesMyBcaQrisEmailWithPaymentToAndAcquirerWithoutBillPaymentFalsePositive() {
        RawEmailInput email = new RawEmailInput(
                "msg-mybca-qris",
                "BCA <bca@bca.co.id>",
                "Internet Transaction",
                """
                Hello USER,
                You just made a transaction through myBCA.
                Here are the details of your transaction :

                Status : Successful
                Transaction Date : 29 Dec 2026 08:12:02
                Transaction Type : QRIS Payment
                Payment to : Oppa RiceBowl
                Merchant Location : Kota Jakarta , 12970, ID
                Acquirer : GoPay
                Merchant PAN : 9360091534044995048
                Terminal ID : 404499504
                Source of Fund : TAHAPAN - 8470****15
                Customer PAN : 9360001410113395122
                Total Payment : IDR 12,000.00
                RRN : 341331633
                Reference No. : 9527120261229081158186QRS1785084043
                Please save this email as your transaction reference.
                If you do not recognize this transaction, immediately contact Halo BCA at 1500888.
                Best Regards,
                PT Bank Central Asia Tbk
                This email is generated automatically. Please do not send a response to this email.
                For inquiries and other banking information, please contact BCA
                haloBCA App bca.co.id/halobca Halo BCA 1500888 Whatsapp BCA Email Halo BCA
                """,
                Instant.parse("2026-12-29T01:12:30Z")
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        ParsedTransaction tx = result.transaction();
        assertThat(tx.bankName()).isEqualTo("BCA");
        assertThat(tx.amount()).isEqualByComparingTo("12000.00");
        assertThat(tx.currency()).isEqualTo("IDR");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(tx.category()).isEqualTo("QRIS");
        assertThat(tx.description()).isEqualTo("Oppa RiceBowl");
        assertThat(tx.externalReference()).isEqualTo("341331633");
        assertThat(tx.transactionDate()).isEqualTo(Instant.parse("2026-12-29T01:12:02Z"));
    }

    @Test
    void parsesLivinMandiriQrisEmailWithTwoLinePenerimaAndSplitDateTime() {
        RawEmailInput email = new RawEmailInput(
                "msg-livin-qris",
                "Bank Mandiri <notifikasi@bankmandiri.co.id>",
                "Notifikasi Transaksi QR",
                """
                Berikut adalah detail transaksi Anda dengan QR:

                Penerima
                IDM QRIS LIVIN
                Jakarta Utara - ID

                Tanggal 29 Des 2026
                Jam 07:51:17 WIB
                Nominal Transaksi Rp 48.500,00
                No. Referensi 612294723209
                No. Referensi QRIS CPM-636330652522
                Merchant PAN 9360000071017497204
                Customer PAN 9360000812149829183
                Pengakuisisi ShopeePay
                Terminal ID 73362456

                Sumber Dana
                Mandiri Tabungan Now
                ****2918

                Simpan email ini sebagai referensi transaksi Anda. Terima kasih telah bertransaksi di aplikasi Livin' by Mandiri.
                mandiri call 14000
                """,
                Instant.parse("2026-12-29T00:52:00Z")
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        ParsedTransaction tx = result.transaction();
        assertThat(tx.bankName()).isEqualTo("Mandiri");
        assertThat(tx.amount()).isEqualByComparingTo("48500.00");
        assertThat(tx.currency()).isEqualTo("IDR");
        assertThat(tx.transactionType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(tx.category()).isEqualTo("QRIS");
        assertThat(tx.description()).isEqualTo("IDM QRIS LIVIN");
        assertThat(tx.externalReference()).isEqualTo("612294723209");
        assertThat(tx.transactionDate()).isEqualTo(Instant.parse("2026-12-29T00:51:17Z"));
    }

    @Test
    void ignoresStandalonePenerimaWhenFollowedByAnotherFieldLabel() {
        RawEmailInput email = new RawEmailInput(
                "msg-mandiri-empty-penerima",
                "notifikasi@bankmandiri.co.id",
                "Pembayaran QRIS Berhasil",
                """
                Penerima
                Tanggal 29 Des 2026
                Jam 07:51:17 WIB
                Nominal Transaksi Rp 20.000,00
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().bankName()).isEqualTo("Mandiri");
        assertThat(result.transaction().description()).isEqualTo("Pembayaran QRIS Berhasil");
    }

    @Test
    void parsesEnglishMandiriMerchantNameAndBcaPenyediaJasaAndTotalMerchantName() {
        RawEmailInput englishMandiri = new RawEmailInput(
                "msg-mandiri-en",
                "notifikasi@bankmandiri.co.id",
                "QRIS Payment Notification",
                """
                Merchant Name : Oppa RiceBowl
                Transaction Date : 29 Dec 2026
                Transaction Time : 08:12:02
                Amount : IDR 32,000.00
                """,
                null
        );
        EmailParseResult enResult = parser.parse(englishMandiri);
        assertThat(enResult.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(enResult.transaction().bankName()).isEqualTo("Mandiri");
        assertThat(enResult.transaction().description()).isEqualTo("Oppa RiceBowl");
        assertThat(enResult.transaction().transactionDate()).isEqualTo(Instant.parse("2026-12-29T01:12:02Z"));

        RawEmailInput bcaBill = new RawEmailInput(
                "msg-bca-bill",
                "bca@bca.co.id",
                "Internet Transaction",
                """
                Status : Successful
                Transaction Date : 29 Dec 2026 09:00:00
                Penyedia Jasa : IndiHome
                Total Payment : IDR 350,000.00
                """,
                null
        );
        EmailParseResult billResult = parser.parse(bcaBill);
        assertThat(billResult.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(billResult.transaction().bankName()).isEqualTo("BCA");
        assertThat(billResult.transaction().category()).isEqualTo("BILL_PAYMENT");
        assertThat(billResult.transaction().description()).isEqualTo("IndiHome");

        RawEmailInput totalBuah = new RawEmailInput(
                "msg-total-buah",
                "notifikasi@bankmandiri.co.id",
                "Pembayaran QRIS Berhasil",
                """
                Penerima
                Total Buah Segar
                Jakarta Selatan - ID
                Tanggal 29 Des 2026
                Jam 10:00:00 WIB
                Nominal Transaksi Rp 75.000,00
                """,
                null
        );
        EmailParseResult totalBuahResult = parser.parse(totalBuah);
        assertThat(totalBuahResult.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(totalBuahResult.transaction().description()).isEqualTo("Total Buah Segar");

        RawEmailInput emptyPenerimaBeforeCatatan = new RawEmailInput(
                "msg-penerima-catatan",
                "notifikasi@bankmandiri.co.id",
                "Transfer Berhasil",
                """
                Penerima
                Catatan : Makan siang
                Tanggal 29 Des 2026
                Jam 12:00:00 WIB
                Nominal Transaksi Rp 25.000,00
                """,
                null
        );
        EmailParseResult catatanResult = parser.parse(emptyPenerimaBeforeCatatan);
        assertThat(catatanResult.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(catatanResult.transaction().description()).isEqualTo("Makan siang");
    }

    @Test
    void ignoresBalanceLabelThatStartsWithJumlahOrTotal() {
        RawEmailInput email = new RawEmailInput(
                "msg-balance-trap",
                "alerts@bank.id",
                "Pembayaran Tagihan PLN Berhasil",
                """
                Jumlah Saldo: Rp 10.000.000
                Total Biaya Admin: Rp 3.000
                Nominal Pembayaran: Rp 450.000
                Tanggal: 26/12/2026 12:00 WIB
                """,
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().amount()).isEqualByComparingTo("450000");
        assertThat(result.transaction().category()).isEqualTo("BILL_PAYMENT");
    }

    @Test
    void treatsSameAmountWithDifferentDecimalScalesAsNonConflicting() {
        RawEmailInput email = new RawEmailInput(
                "msg-same-scale",
                "alerts@bank.id",
                "Pembayaran QRIS Rp 50.000",
                "Anda berhasil membayar IDR 50,000.00 di Kopi Susu pada 26/12/2026 10:00 WIB.",
                null
        );

        EmailParseResult result = parser.parse(email);

        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().amount()).isEqualByComparingTo("50000");
        assertThat(result.transaction().currency()).isEqualTo("IDR");
    }

    @Test
    void marksOtpSecurityAlertStatementAndFailedTransactionsAsNotATransaction() {
        RawEmailInput otpEmail = new RawEmailInput(
                "msg-otp",
                "noreply@bank.id",
                "Kode OTP Transaksi Anda",
                "Kode OTP Anda adalah 482910 untuk pembayaran Rp 500.000.",
                Instant.now()
        );
        assertThat(parser.parse(otpEmail).status()).isEqualTo(ParseStatus.NOT_A_TRANSACTION);

        RawEmailInput failedEmail = new RawEmailInput(
                "msg-failed",
                "bca@bca.co.id",
                "Notifikasi Transaksi",
                """
                Status : Gagal
                Jenis Transaksi : Transfer ke Rekening BCA
                Nominal : IDR 150,000.00
                Tanggal : 26 Dec 2026 14:30:05 WIB
                """,
                Instant.now()
        );
        assertThat(parser.parse(failedEmail).status()).isEqualTo(ParseStatus.NOT_A_TRANSACTION);

        RawEmailInput pendingEmail = new RawEmailInput(
                "msg-pending",
                "billing@merchant.id",
                "Menunggu Pembayaran Tagihan",
                "Total Pembayaran: Rp 200.000. Harap selesaikan sebelum jatuh tempo 30/12/2026.",
                Instant.now()
        );
        assertThat(parser.parse(pendingEmail).status()).isEqualTo(ParseStatus.NOT_A_TRANSACTION);

        RawEmailInput statementEmail = new RawEmailInput(
                "msg-statement",
                "estatement@bank.id",
                "E-Statement Rekening Bulanan Desember 2026",
                "Laporan mutasi bulanan Anda telah tersedia. Saldo akhir Rp 12.000.000.",
                Instant.now()
        );
        assertThat(parser.parse(statementEmail).status()).isEqualTo(ParseStatus.NOT_A_TRANSACTION);

        RawEmailInput unrelatedEmail = new RawEmailInput(
                "msg-other",
                "friend@example.com",
                "Jadwal Meeting Besok",
                "Halo, besok kita diskusi jam 10 pagi ya.",
                Instant.now()
        );
        assertThat(parser.parse(unrelatedEmail).status()).isEqualTo(ParseStatus.NOT_A_TRANSACTION);
    }

    @Test
    void returnsUncertainWhenFinancialEmailLacksAmountOrDirectionOrDateOrHasConflictingAmounts() {
        RawEmailInput missingAmount = new RawEmailInput(
                "msg-no-amount",
                "alerts@bank.id",
                "Pembayaran Berhasil",
                "Pembayaran Anda telah berhasil diproses pada 26/12/2026 10:00 WIB.",
                Instant.now()
        );
        EmailParseResult missingAmountResult = parser.parse(missingAmount);
        assertThat(missingAmountResult.status()).isEqualTo(ParseStatus.UNCERTAIN);
        assertThat(missingAmountResult.transaction()).isNull();
        assertThat(missingAmountResult.reason()).isNotBlank();

        RawEmailInput zeroAmount = new RawEmailInput(
                "msg-zero",
                "alerts@bank.id",
                "Pembayaran Berhasil",
                "Nominal: Rp 0,00\nTanggal: 26/12/2026 10:00 WIB",
                Instant.now()
        );
        assertThat(parser.parse(zeroAmount).status()).isEqualTo(ParseStatus.UNCERTAIN);

        RawEmailInput ambiguousDirection = new RawEmailInput(
                "msg-ambiguous-dir",
                "alerts@bank.id",
                "Notifikasi Transaksi",
                "Transaksi berhasil sebesar Rp 100.000 pada 26/12/2026 10:00 WIB.",
                Instant.now()
        );
        EmailParseResult ambiguousDirResult = parser.parse(ambiguousDirection);
        assertThat(ambiguousDirResult.status()).isEqualTo(ParseStatus.UNCERTAIN);
        assertThat(ambiguousDirResult.reason()).contains("transaction type");

        RawEmailInput missingDate = new RawEmailInput(
                "msg-missing-date",
                "alerts@bank.id",
                "Pembayaran Berhasil",
                "Pembayaran sebesar Rp 75.000 di Toko Buku berhasil.",
                null
        );
        EmailParseResult missingDateResult = parser.parse(missingDate);
        assertThat(missingDateResult.status()).isEqualTo(ParseStatus.UNCERTAIN);
        assertThat(missingDateResult.reason()).contains("date");

        RawEmailInput conflictingAmounts = new RawEmailInput(
                "msg-conflict",
                "alerts@bank.id",
                "Pembayaran Berhasil",
                "Pembayaran Rp 50.000 dan Rp 75.000 pada 26/12/2026 10:00 WIB.",
                Instant.now()
        );
        EmailParseResult conflictResult = parser.parse(conflictingAmounts);
        assertThat(conflictResult.status()).isEqualTo(ParseStatus.UNCERTAIN);
        assertThat(conflictResult.reason()).contains("conflicting");
    }

    @Test
    void handlesNullBlankAndOversizedUntrustedInputsSafely() {
        assertThat(parser.parse(null).status()).isEqualTo(ParseStatus.NOT_A_TRANSACTION);
        assertThat(parser.parse(new RawEmailInput("m-empty", "a@b.com", "  ", "\n\t", null)).status())
                .isEqualTo(ParseStatus.NOT_A_TRANSACTION);

        String longNote = "A".repeat(800);
        RawEmailInput oversized = new RawEmailInput(
                "msg-oversized",
                "alerts@bank.id",
                "Pembayaran\u0000 Berhasil",
                "Penerima: Toko\u0007 Maju\nCatatan: " + longNote + "\nNominal: Rp 10.000\nTanggal: 26/12/2026 10:00 WIB",
                null
        );

        EmailParseResult result = parser.parse(oversized);
        assertThat(result.status()).isEqualTo(ParseStatus.PARSED);
        assertThat(result.transaction().description().length()).isLessThanOrEqualTo(500);
        assertThat(result.transaction().description()).doesNotContain("\u0000").doesNotContain("\u0007");
    }

    @ParameterizedTest
    @CsvSource({
            "'150,000.00', 150000.00",
            "'1,250,000.50', 1250000.50",
            "'150.000,00', 150000.00",
            "'1.250.000,50', 1250000.50",
            "'1.500.000', 1500000",
            "'1,500,000', 1500000",
            "'150.000', 150000",
            "'150,000', 150000",
            "'50.000,-', 50000",
            "'50000', 50000",
            "'12.50', 12.50",
            "'12,50', 12.50",
            "'0.75', 0.75"
    })
    void parsesValidMonetaryFormatsExactlyAsBigDecimal(String raw, String expected) {
        BigDecimal parsed = MonetaryAmountExtractor.parseMonetaryAmount(raw);
        assertThat(parsed).isNotNull();
        assertThat(parsed).isEqualByComparingTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "   ",
            "0",
            "0.00",
            "0,00",
            "-5000",
            "1500.000",
            "12.34567",
            "1.23.456",
            "abc",
            "10000000000000000"
    })
    void rejectsZeroNegativeOverflowOrMalformedAmounts(String raw) {
        assertThat(MonetaryAmountExtractor.parseMonetaryAmount(raw)).isNull();
    }
}
