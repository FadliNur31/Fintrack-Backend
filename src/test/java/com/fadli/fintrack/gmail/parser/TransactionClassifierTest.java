package com.fadli.fintrack.gmail.parser;

import com.fadli.fintrack.transaction.entity.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionClassifierTest {

    @Test
    void doesNotMisclassifyInternetBankingGenericTagihanOrPajakAsBillPayment() {
        String qrisCategory = TransactionClassifier.inferCategory(
                "Internet Transaction",
                List.of(
                        "Transaction Type : QRIS Payment",
                        "Payment to : Oppa RiceBowl",
                        "Total Tagihan : Rp 12.000",
                        "Sudah termasuk pajak"
                ),
                TransactionType.EXPENSE
        );
        assertThat(qrisCategory).isEqualTo("QRIS");

        String transferCategory = TransactionClassifier.inferCategory(
                "KlikBCA Internet Banking",
                List.of("Jenis Transaksi : Transfer ke Rekening BCA", "Total Tagihan : Rp 150.000"),
                TransactionType.EXPENSE
        );
        assertThat(transferCategory).isEqualTo("TRANSFER");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Pembayaran Tagihan PLN Berhasil",
            "Pembayaran Tagihan Listrik",
            "Tagihan PDAM Kota Jakarta",
            "Pembayaran BPJS Kesehatan",
            "Tagihan IndiHome Bulanan",
            "Pembelian Pulsa Telkomsel",
            "Pembelian Paket Internet 20GB"
    })
    void classifiesGenuineUtilityAndTelecomBillsAsBillPayment(String subject) {
        assertThat(TransactionClassifier.inferCategory(subject, List.of("Nominal: Rp 100.000"), TransactionType.EXPENSE))
                .isEqualTo("BILL_PAYMENT");
    }

    @Test
    void ignoresAcquirerAndSumberDanaMetadataWhenInferringCategory() {
        String myBcaCategory = TransactionClassifier.inferCategory(
                "Internet Transaction",
                List.of(
                        "Transaction Type : QRIS Payment",
                        "Payment to : Oppa RiceBowl",
                        "Acquirer : GoPay",
                        "Source of Fund : Savings Account - 8470****15"
                ),
                TransactionType.EXPENSE
        );
        assertThat(myBcaCategory).isEqualTo("QRIS");

        String mandiriCategory = TransactionClassifier.inferCategory(
                "Notifikasi Transaksi",
                List.of(
                        "Penerima",
                        "IDM QRIS LIVIN",
                        "Pengakuisisi ShopeePay",
                        "Sumber Dana",
                        "Mandiri Tabungan Now",
                        "****2918"
                ),
                TransactionType.EXPENSE
        );
        assertThat(mandiriCategory).isEqualTo("QRIS");

        String savingsCategory = TransactionClassifier.inferCategory(
                "Transfer ke Kantong Nabung Berhasil",
                List.of("Tujuan: Kantong Nabung Dana Darurat"),
                TransactionType.EXPENSE
        );
        assertThat(savingsCategory).isEqualTo("SAVINGS");
    }

    @Test
    void handlesTwoLineAcquirerPluralSourceOfFundsAndSingleLineSumberDanaWithoutSwallowingFields() {
        String twoLineAcquirer = TransactionClassifier.inferCategory(
                "Notifikasi Transaksi QR",
                List.of(
                        "Penerima",
                        "IDM QRIS LIVIN",
                        "Pengakuisisi",
                        "ShopeePay",
                        "Source of Funds : Savings Account"
                ),
                TransactionType.EXPENSE
        );
        assertThat(twoLineAcquirer).isEqualTo("QRIS");

        String singleLineSourceBeforeBill = TransactionClassifier.inferCategory(
                "Notifikasi Transaksi",
                List.of(
                        "Sumber Dana",
                        "Mandiri Tabungan Now",
                        "Penyedia Jasa : PLN"
                ),
                TransactionType.EXPENSE
        );
        assertThat(singleLineSourceBeforeBill).isEqualTo("BILL_PAYMENT");
    }
}
