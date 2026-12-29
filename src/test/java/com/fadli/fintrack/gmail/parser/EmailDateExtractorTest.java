package com.fadli.fintrack.gmail.parser;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EmailDateExtractorTest {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    @Test
    void combinesSplitDateAndJamLinesWithTimezone() {
        Instant extracted = EmailDateExtractor.extract(
                List.of("Tanggal 29 Des 2026", "Jam 07:51:17 WIB", "Nominal Transaksi Rp 48.500,00"),
                null,
                JAKARTA
        );

        assertThat(extracted).isEqualTo(Instant.parse("2026-12-29T00:51:17Z"));
    }

    @Test
    void combinesSplitDateAndWaktuLinesWithDotTimeAndWitaTimezone() {
        Instant extracted = EmailDateExtractor.extract(
                List.of("Tanggal : 29/12/2026", "Waktu : 14.30 WITA"),
                null,
                JAKARTA
        );

        assertThat(extracted).isEqualTo(Instant.parse("2026-12-29T06:30:00Z"));
    }

    @Test
    void preservesInlineTimestampWithoutBeingOverwrittenByAnotherTimeLine() {
        Instant extracted = EmailDateExtractor.extract(
                List.of("Transaction Date : 29 Dec 2026 08:12:02", "Jam 23:59:59 WIB"),
                null,
                JAKARTA
        );

        assertThat(extracted).isEqualTo(Instant.parse("2026-12-29T01:12:02Z"));
    }

    @Test
    void combinesJamTransaksiTransactionTimeBareTimeAfterBrAndTwoLineJamLabel() {
        assertThat(EmailDateExtractor.extract(
                List.of("Tanggal Transaksi : 29 Des 2026", "Jam Transaksi : 07:51:17 WIB"),
                null,
                JAKARTA
        )).isEqualTo(Instant.parse("2026-12-29T00:51:17Z"));

        assertThat(EmailDateExtractor.extract(
                List.of("Transaction Date : 29 Dec 2026", "Transaction Time : 08:12:02"),
                null,
                JAKARTA
        )).isEqualTo(Instant.parse("2026-12-29T01:12:02Z"));

        assertThat(EmailDateExtractor.extract(
                List.of("Tanggal 29 Des 2026", "07:51:17 WIB"),
                null,
                JAKARTA
        )).isEqualTo(Instant.parse("2026-12-29T00:51:17Z"));

        assertThat(EmailDateExtractor.extract(
                List.of("Tanggal 29 Des 2026", "Jam", "07:51:17 WIB"),
                null,
                JAKARTA
        )).isEqualTo(Instant.parse("2026-12-29T00:51:17Z"));
    }

    @Test
    void defaultsToMidnightWhenDateLineHasNoSeparateTimeLine() {
        Instant extracted = EmailDateExtractor.extract(
                List.of("Tanggal Transaksi : 29 Des 2026", "Nominal : Rp 50.000"),
                null,
                JAKARTA
        );

        assertThat(extracted).isEqualTo(Instant.parse("2026-12-28T17:00:00Z"));
    }
}
