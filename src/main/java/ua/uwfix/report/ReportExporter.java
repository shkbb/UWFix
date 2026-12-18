package ua.uwfix.report;

import ua.uwfix.i18n.I18n;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

/**
 * Збереження звіту «Перевірити всі ігри» у файл.
 * <ul>
 *   <li><b>CSV</b> — для Excel / LibreOffice Calc: роздільник «;» (так його розпізнає Excel з українськими
 *       регіональними налаштуваннями), кодування UTF-8 з позначкою BOM — без неї Excel покаже кирилицю
 *       «кракозябрами». Значення з роздільником, лапками чи переносом беруться в лапки (RFC 4180);</li>
 *   <li><b>HTML</b> — самодостатня сторінка з таблицею й підсумком, відкривається будь-яким браузером.</li>
 * </ul>
 */
public final class ReportExporter {

    private static final char SEPARATOR = ';';
    private static final String BOM = "﻿";

    private ReportExporter() {
    }

    public static void save(List<GameReport> reports, Path file, String appVersion) throws IOException {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String text = name.endsWith(".csv") ? toCsv(reports) : toHtml(reports, appVersion, LocalDateTime.now());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ CSV

    static String toCsv(List<GameReport> reports) {
        StringBuilder sb = new StringBuilder(BOM);
        row(sb, columns());
        for (GameReport r : reports) {
            row(sb, List.of(r.game().name(), r.game().source().displayName(), engine(r), r.antiCheat(),
                    String.valueOf(r.files()), String.valueOf(r.places()), String.valueOf(r.toChange()),
                    status(r), r.game().installDir().toString()));
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, List<String> cells) {
        StringJoiner joiner = new StringJoiner(String.valueOf(SEPARATOR));
        for (String cell : cells) {
            joiner.add(csvCell(cell));
        }
        sb.append(joiner).append("\r\n");
    }

    /** Значення з роздільником, лапками чи переносом рядка — у лапках, лапки всередині подвоюються. */
    static String csvCell(String value) {
        if (value.indexOf(SEPARATOR) < 0 && value.indexOf('"') < 0 && value.indexOf('\n') < 0
                && value.indexOf('\r') < 0) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    // ------------------------------------------------------------------ HTML

    static String toHtml(List<GameReport> reports, String appVersion, LocalDateTime time) {
        StringBuilder rows = new StringBuilder();
        for (GameReport r : reports) {
            rows.append("<tr class=\"").append(r.status().name().toLowerCase(Locale.ROOT)).append("\">")
                    .append(td(r.game().name())).append(td(r.game().source().displayName()))
                    .append(td(engine(r))).append(td(r.antiCheat()))
                    .append(tdNum(r.files())).append(tdNum(r.places())).append(tdNum(r.toChange()))
                    .append("<td><span class=\"badge\">").append(esc(status(r))).append("</span></td>")
                    .append("</tr>\n");
        }
        StringBuilder head = new StringBuilder();
        for (String c : columns().subList(0, 8)) {
            head.append("<th>").append(esc(c)).append("</th>");
        }
        long fixed = count(reports, GameReport.Status.FIXED);
        long updated = count(reports, GameReport.Status.UPDATED);
        long notFixed = count(reports, GameReport.Status.NOT_FIXED);
        long notFound = count(reports, GameReport.Status.NOT_FOUND);
        String summary = I18n.t("report.html.summary", reports.size(), fixed, updated, notFixed, notFound);
        String when = time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));

        return """
                <!DOCTYPE html>
                <html lang="%s">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s</title>
                <style>
                  body { font-family: "Segoe UI", "Noto Sans", sans-serif; background: #121419; color: #e7e9ee; margin: 32px; }
                  h1 { font-size: 22px; margin: 0 0 4px; }
                  p.meta { color: #8e96a4; margin: 0 0 18px; }
                  p.summary { margin: 0 0 18px; }
                  table { border-collapse: collapse; width: 100%%; background: #1d2129; }
                  th, td { padding: 8px 12px; border-bottom: 1px solid #2c323d; text-align: left; }
                  th { color: #8e96a4; font-weight: 600; font-size: 13px; }
                  td.num { text-align: right; font-variant-numeric: tabular-nums; }
                  .badge { padding: 2px 8px; border-radius: 10px; background: #2c323d; font-size: 12px; white-space: nowrap; }
                  tr.fixed .badge { background: rgba(76, 195, 138, .2); color: #4cc38a; }
                  tr.updated .badge, tr.not_fixed .badge { background: rgba(242, 169, 59, .2); color: #f2a93b; }
                  tr.error .badge { background: rgba(240, 97, 109, .2); color: #f0616d; }
                  tr.not_found td { color: #8e96a4; }
                </style>
                </head>
                <body>
                <h1>%s</h1>
                <p class="meta">UWFix %s · %s</p>
                <p class="summary">%s</p>
                <table>
                <thead><tr>%s</tr></thead>
                <tbody>
                %s</tbody>
                </table>
                </body>
                </html>
                """.formatted(I18n.language().code(), esc(I18n.t("report.html.title")), esc(I18n.t("report.html.title")),
                esc(appVersion), esc(when), esc(summary), head, rows);
    }

    private static long count(List<GameReport> reports, GameReport.Status status) {
        return reports.stream().filter(r -> r.status() == status).count();
    }

    private static String td(String text) {
        return "<td>" + esc(text) + "</td>";
    }

    private static String tdNum(int value) {
        return "<td class=\"num\">" + value + "</td>";
    }

    /** Екранування для HTML: назви ігор можуть містити &, <, >, лапки. */
    static String esc(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    // ------------------------------------------------------------------ спільне

    static List<String> columns() {
        return List.of(I18n.t("check.col.game"), I18n.t("check.col.source"), I18n.t("check.col.engine"),
                I18n.t("check.col.antiCheat"), I18n.t("check.col.files"), I18n.t("check.col.places"),
                I18n.t("check.col.toChange"), I18n.t("check.col.status"), I18n.t("check.col.path"));
    }

    static String engine(GameReport r) {
        return r.engine() == null ? "" : r.engine().displayName();
    }

    /** Стан текстом: «Виправлено · 3440×1440», «Помилка: …». */
    public static String status(GameReport r) {
        String text = I18n.t("check.status." + r.status().name().toLowerCase(Locale.ROOT));
        if (!r.fixedFor().isEmpty()) {
            text += " · " + r.fixedFor();
        }
        if (!r.error().isEmpty()) {
            text += ": " + r.error();
        }
        return text;
    }
}
