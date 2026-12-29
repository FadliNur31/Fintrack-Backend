package com.fadli.fintrack.gmail.parser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BankNameDetectorTest {

    @ParameterizedTest
    @CsvSource({
            "'bca@bca.co.id', BCA",
            "'BCA <no-reply@mail.bca.co.id>', BCA",
            "'Bank Mandiri <notifikasi@bankmandiri.co.id>', Mandiri",
            "'notif@alerts.bankmandiri.co.id', Mandiri",
            "'alerts@bni.co.id', BNI",
            "'notif@bri.co.id', BRI",
            "'noreply@seabank.co.id', SeaBank",
            "'noreply@jago.com', Jago",
            "'notif@bankbsi.co.id', BSI",
            "'alerts@cimbniaga.co.id', CIMB Niaga",
            "'notif@permatabank.co.id', Permata",
            "'notif@ocbc.id', OCBC",
            "'notif@danamon.co.id', Danamon",
            "'notif@blubybcadigital.id', blu"
    })
    void detectsBankFromSenderDomainIncludingDisplayNamesAndSubdomains(String fromHeader, String expectedBank) {
        assertThat(BankNameDetector.detect(fromHeader, "Notifikasi Transaksi", List.of())).isEqualTo(expectedBank);
    }

    @Test
    void fallsBackToIssuingAppOrFooterSignatureWhenSenderDomainIsGeneric() {
        assertThat(BankNameDetector.detect(
                "forwarder@gmail.com",
                "Internet Transaction",
                List.of("You just made a transaction through myBCA.", "PT Bank Central Asia Tbk")
        )).isEqualTo("BCA");

        assertThat(BankNameDetector.detect(
                "forwarder@gmail.com",
                "Notifikasi Transaksi",
                List.of("Terima kasih telah bertransaksi di aplikasi Livin' by Mandiri.", "mandiri call 14000")
        )).isEqualTo("Mandiri");
    }

    @Test
    void ignoresAcquirerAndCounterpartyLinesAndReturnsNullWhenUnknown() {
        assertThat(BankNameDetector.detect(
                "alerts@unknown.example.com",
                "Pembayaran Berhasil",
                List.of(
                        "Acquirer : DANA",
                        "Pengakuisisi Bank Mandiri",
                        "Transfer ke Rekening BCA",
                        "Penerima : PT Bank Central Asia Tbk"
                )
        )).isNull();

        assertThat(BankNameDetector.detect(
                "bca@bca.co.id",
                "Internet Transaction",
                List.of("Acquirer : DANA", "Pengakuisisi : Bank Mandiri")
        )).isEqualTo("BCA");
    }
}
