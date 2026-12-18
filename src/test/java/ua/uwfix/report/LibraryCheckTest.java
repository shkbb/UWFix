package ua.uwfix.report;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ua.uwfix.analysis.GameAnalyzer;
import ua.uwfix.i18n.I18n;
import ua.uwfix.i18n.Language;
import ua.uwfix.model.AspectRatio;
import ua.uwfix.model.Game;
import ua.uwfix.model.GameSource;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.patch.PatchStore;
import ua.uwfix.patch.Patcher;
import ua.uwfix.testing.SyntheticPe;
import ua.uwfix.util.ProgressListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** «Перевірити всі ігри» на штучній бібліотеці і збереження звіту. */
class LibraryCheckTest {

    private static final Set<ValueFormat> FLOAT = EnumSet.of(ValueFormat.FLOAT32);

    @TempDir
    Path dir;

    @AfterEach
    void resetLanguage() {
        I18n.setLanguage(Language.EN);
    }

    @Test
    void reportsEveryGameState() throws Exception {
        Game witcher = game("Witcher Like", "bin/x64_dx12/witcher3.exe");
        Game fixed = game("Fixed Game", "bin/game.exe");
        Game empty = new Game(GameSource.STEAM, "3", "No Ratio", Files.createDirectories(dir.resolve("No Ratio")));
        Files.write(empty.installDir().resolve("game.exe"), new byte[100_000]);
        Game anti = game("Arena", "Arena.exe");
        Files.createDirectories(anti.installDir().resolve("EasyAntiCheat"));

        PatchStore store = new PatchStore(dir.resolve("state.json"));
        Patcher patcher = new Patcher(store);
        patcher.apply(fixed.id(), fixed.name(), fixed.installDir().resolve("bin/game.exe"),
                new AspectRatio(3440, 1440), FLOAT, ProgressListener.NONE);

        List<GameReport> reports = new LibraryCheck(new GameAnalyzer(), patcher)
                .run(List.of(witcher, fixed, empty, anti), FLOAT, ProgressListener.NONE);

        GameReport w = reports.get(0);
        assertEquals(GameReport.Status.NOT_FIXED, w.status());
        assertEquals(3, w.places());
        assertEquals(2, w.toChange(), "код і константа, але не масив");
        assertEquals(GameReport.Status.FIXED, reports.get(1).status());
        assertEquals("3440×1440", reports.get(1).fixedFor());
        assertEquals(GameReport.Status.NOT_FOUND, reports.get(2).status());
        assertEquals("Easy Anti-Cheat", reports.get(3).antiCheat());
        // перевірка нічого не змінює
        assertTrue(Files.readAllBytes(witcher.installDir().resolve("bin/x64_dx12/witcher3.exe")).length > 0);
        assertEquals(1, store.all().size());
    }

    @Test
    void csvIsExcelFriendly() {
        I18n.setLanguage(Language.UK);
        GameReport r = new GameReport(new Game(GameSource.STEAM, "1", "Тест; \"гра\"", dir), null, "", 1, 3, 2,
                GameReport.Status.NOT_FIXED, "", "");
        String csv = ReportExporter.toCsv(List.of(r));
        assertTrue(csv.startsWith("﻿Гра;Лаунчер;"), "BOM для Excel, роздільник «;»");
        assertTrue(csv.contains("\"Тест; \"\"гра\"\"\";Steam;"), "лапки й роздільник у назві — за RFC 4180");
        assertTrue(csv.contains(";3;2;Не виправлено;"));
        assertEquals("plain", ReportExporter.csvCell("plain"));
    }

    @Test
    void htmlEscapesNamesAndShowsSummary() throws IOException {
        GameReport r = new GameReport(new Game(GameSource.GOG, "1", "<Tom & Jerry>", dir), null, "", 1, 3, 2,
                GameReport.Status.FIXED, "3440×1440", "");
        String html = ReportExporter.toHtml(List.of(r), "1.10.0", LocalDateTime.of(2026, 12, 18, 12, 0));
        assertTrue(html.contains("&lt;Tom &amp; Jerry&gt;"));
        assertFalse(html.contains("<Tom & Jerry>"));
        assertTrue(html.contains("<tr class=\"fixed\">"));
        assertTrue(html.contains("Fixed · 3440×1440"));
        assertTrue(html.contains("UWFix 1.10.0 · 2026-12-18 12:00"));
        assertTrue(html.contains("Games: 1 · fixed: 1"));

        Path file = dir.resolve("report.html");
        ReportExporter.save(List.of(r), file, "1.10.0");
        assertTrue(Files.readString(file, StandardCharsets.UTF_8).startsWith("<!DOCTYPE html>"));
    }

    private Game game(String name, String exe) throws IOException {
        Path folder = dir.resolve(name);
        Path file = folder.resolve(exe);
        Files.createDirectories(file.getParent());
        byte[] pe = SyntheticPe.witcherLike();
        byte[] big = new byte[Math.max(pe.length, 100_000)];
        System.arraycopy(pe, 0, big, 0, pe.length);
        Files.write(file, big);
        return new Game(GameSource.STEAM, String.valueOf(Math.abs(name.hashCode())), name, folder);
    }
}
