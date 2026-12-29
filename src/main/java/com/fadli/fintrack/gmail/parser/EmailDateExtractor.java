package com.fadli.fintrack.gmail.parser;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class EmailDateExtractor {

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

    private static final Pattern YMD_DATE = Pattern.compile(
            "\\b(\\d{4})[/-](\\d{1,2})[/-](\\d{1,2})" + TIME_AND_ZONE + "(?![0-9])",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DMY_NUMERIC_DATE = Pattern.compile(
            "\\b(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4})" + TIME_AND_ZONE + "(?![0-9])",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DMY_NAMED_DATE = Pattern.compile(
            "\\b(\\d{1,2})[\\s-]+?" + MONTH_NAMES + "[\\s-]+?(\\d{4})" + TIME_AND_ZONE + "(?![0-9])",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern MDY_NAMED_DATE = Pattern.compile(
            "\\b" + MONTH_NAMES + "\\s+(\\d{1,2}),?\\s+(\\d{4})" + TIME_AND_ZONE + "(?![0-9])",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TIME_LABEL_LINE = Pattern.compile(
            "(?i)^\\s*(?:jam(?:\\s+transaksi)?|waktu(?:\\s+transaksi)?|(?:transaction\\s+)?time|pukul)\\s*(?:[:=\\-]\\s*|\\s+)(\\d{1,2})[:.](\\d{2})(?:[:.](\\d{2}))?\\s*(WIB|WITA|WIT|UTC|GMT|Z|[+-]\\d{2}:?\\d{2})?\\b"
    );
    private static final Pattern STANDALONE_TIME_LABEL = Pattern.compile(
            "(?i)^\\s*(?:jam(?:\\s+transaksi)?|waktu(?:\\s+transaksi)?|(?:transaction\\s+)?time)\\s*[:=\\-]?\\s*$"
    );
    private static final Pattern BARE_TIME_LINE = Pattern.compile(
            "(?i)^\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s*(WIB|WITA|WIT|UTC|GMT|Z|[+-]\\d{2}:?\\d{2})?\\s*$"
    );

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

    private EmailDateExtractor() {
    }

    static Instant extract(List<String> contentLines, Instant fallbackReceivedAt, ZoneId defaultZoneId) {
        for (int i = 0; i < contentLines.size(); i++) {
            String line = contentLines.get(i);
            if (!NON_TRANSACTION_DATE_LINE.matcher(line).find() && DATE_LABEL_LINE.matcher(line).find()) {
                Instant parsed = resolveDateMatch(contentLines, i, defaultZoneId);
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        for (int i = 0; i < contentLines.size(); i++) {
            String line = contentLines.get(i);
            if (!NON_TRANSACTION_DATE_LINE.matcher(line).find()) {
                Instant parsed = resolveDateMatch(contentLines, i, defaultZoneId);
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return fallbackReceivedAt;
    }

    private static Instant resolveDateMatch(List<String> contentLines, int dateLineIndex, ZoneId defaultZoneId) {
        ParsedDate parsed = parseDateFromLine(contentLines.get(dateLineIndex), defaultZoneId);
        if (parsed == null) {
            return null;
        }
        if (parsed.exactInstant() != null) {
            return parsed.exactInstant();
        }
        if (parsed.hasTime()) {
            return ZonedDateTime.of(parsed.date(), parsed.time(), parsed.zone()).toInstant();
        }
        ParsedTime separateTime = findSeparateTime(contentLines, dateLineIndex, defaultZoneId);
        if (separateTime != null) {
            return ZonedDateTime.of(parsed.date(), separateTime.time(), separateTime.zone()).toInstant();
        }
        return ZonedDateTime.of(parsed.date(), LocalTime.MIDNIGHT, parsed.zone()).toInstant();
    }

    private static ParsedTime findSeparateTime(List<String> contentLines, int dateLineIndex, ZoneId defaultZoneId) {
        if (dateLineIndex + 1 < contentLines.size()) {
            String nextLine = contentLines.get(dateLineIndex + 1);
            if (!NON_TRANSACTION_DATE_LINE.matcher(nextLine).find()) {
                ParsedTime adjacent = parseTimeLine(nextLine, defaultZoneId);
                if (adjacent != null) {
                    return adjacent;
                }
                ParsedTime bareAdjacent = parseBareTimeLine(nextLine, defaultZoneId);
                if (bareAdjacent != null) {
                    return bareAdjacent;
                }
            }
        }
        for (int i = 0; i < contentLines.size(); i++) {
            if (i == dateLineIndex) {
                continue;
            }
            String line = contentLines.get(i);
            if (NON_TRANSACTION_DATE_LINE.matcher(line).find()) {
                continue;
            }
            ParsedTime candidate = parseTimeLine(line, defaultZoneId);
            if (candidate != null) {
                return candidate;
            }
            if (STANDALONE_TIME_LABEL.matcher(line).matches() && i + 1 < contentLines.size()) {
                ParsedTime nextBare = parseBareTimeLine(contentLines.get(i + 1), defaultZoneId);
                if (nextBare != null) {
                    return nextBare;
                }
            }
        }
        return null;
    }

    private static ParsedTime parseTimeLine(String line, ZoneId defaultZoneId) {
        return extractTimeFromMatcher(TIME_LABEL_LINE.matcher(line), defaultZoneId);
    }

    private static ParsedTime parseBareTimeLine(String line, ZoneId defaultZoneId) {
        return extractTimeFromMatcher(BARE_TIME_LINE.matcher(line), defaultZoneId);
    }

    private static ParsedTime extractTimeFromMatcher(Matcher matcher, ZoneId defaultZoneId) {
        if (!matcher.find()) {
            return null;
        }
        try {
            int hour = Integer.parseInt(matcher.group(1));
            int minute = Integer.parseInt(matcher.group(2));
            int second = matcher.group(3) != null ? Integer.parseInt(matcher.group(3)) : 0;
            LocalTime time = LocalTime.of(hour, minute, second);
            ZoneId zone = resolveZone(matcher.group(4), defaultZoneId);
            return new ParsedTime(time, zone);
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private static ParsedDate parseDateFromLine(String line, ZoneId defaultZoneId) {
        Matcher iso = ISO_OFFSET_DATETIME.matcher(line);
        if (iso.find()) {
            try {
                return ParsedDate.exact(OffsetDateTime.parse(iso.group(1)).toInstant());
            } catch (DateTimeException ignored) {
                // Fall through to other formats
            }
        }

        Matcher ymd = YMD_DATE.matcher(line);
        if (ymd.find()) {
            ParsedDate parsed = buildParsedDate(
                    Integer.parseInt(ymd.group(1)),
                    Integer.parseInt(ymd.group(2)),
                    Integer.parseInt(ymd.group(3)),
                    ymd,
                    defaultZoneId
            );
            if (parsed != null) {
                return parsed;
            }
        }

        Matcher dmyNamed = DMY_NAMED_DATE.matcher(line);
        if (dmyNamed.find()) {
            Integer month = MONTH_LOOKUP.get(dmyNamed.group(2).toLowerCase(Locale.ROOT));
            if (month != null) {
                ParsedDate parsed = buildParsedDate(
                        Integer.parseInt(dmyNamed.group(3)),
                        month,
                        Integer.parseInt(dmyNamed.group(1)),
                        dmyNamed,
                        defaultZoneId
                );
                if (parsed != null) {
                    return parsed;
                }
            }
        }

        Matcher mdyNamed = MDY_NAMED_DATE.matcher(line);
        if (mdyNamed.find()) {
            Integer month = MONTH_LOOKUP.get(mdyNamed.group(1).toLowerCase(Locale.ROOT));
            if (month != null) {
                ParsedDate parsed = buildParsedDate(
                        Integer.parseInt(mdyNamed.group(3)),
                        month,
                        Integer.parseInt(mdyNamed.group(2)),
                        mdyNamed,
                        defaultZoneId
                );
                if (parsed != null) {
                    return parsed;
                }
            }
        }

        Matcher dmyNumeric = DMY_NUMERIC_DATE.matcher(line);
        if (dmyNumeric.find()) {
            return buildParsedDate(
                    Integer.parseInt(dmyNumeric.group(3)),
                    Integer.parseInt(dmyNumeric.group(2)),
                    Integer.parseInt(dmyNumeric.group(1)),
                    dmyNumeric,
                    defaultZoneId
            );
        }

        return null;
    }

    private static ParsedDate buildParsedDate(int year, int month, int day, Matcher matcher, ZoneId defaultZoneId) {
        if (year < 2000 || year > 2100) {
            return null;
        }
        try {
            LocalDate date = LocalDate.of(year, month, day);
            boolean hasTime = matcher.group(4) != null && matcher.group(5) != null;
            LocalTime time = LocalTime.MIDNIGHT;
            if (hasTime) {
                int second = matcher.group(6) != null ? Integer.parseInt(matcher.group(6)) : 0;
                time = LocalTime.of(Integer.parseInt(matcher.group(4)), Integer.parseInt(matcher.group(5)), second);
            }
            ZoneId zone = resolveZone(matcher.group(7), defaultZoneId);
            return new ParsedDate(null, date, time, zone, hasTime);
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private static ZoneId resolveZone(String zoneToken, ZoneId defaultZoneId) {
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

    private record ParsedDate(Instant exactInstant, LocalDate date, LocalTime time, ZoneId zone, boolean hasTime) {
        static ParsedDate exact(Instant instant) {
            return new ParsedDate(instant, null, null, null, true);
        }
    }

    private record ParsedTime(LocalTime time, ZoneId zone) {
    }
}
