package ua.uwfix.cli;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ua.uwfix.i18n.I18n;
import ua.uwfix.i18n.Language;
import ua.uwfix.model.AspectRatio;
import ua.uwfix.model.Game;
import ua.uwfix.model.GameSource;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.patch.PatchRecord;
import ua.uwfix.patch.PatchStore;
import ua.uwfix.patch.Patcher;
import ua.uwfix.util.ProgressListener;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReapplyCommandTest {

    @TempDir
    Path dir;

    @AfterEach
    void resetLanguage() {
        I18n.setLanguage(Language.EN);
    }

    @Test
    void reappliesOnlyFilesChangedByUpdates() throws Exception {
        I18n.setLanguage(Language.UK); // нижче перевіряється український текст журналу
        byte[] original = new byte[10_000];
        System.arraycopy(ValueFormat.FLOAT32.encode(AspectRatio.STANDARD), 0, original, 500, 4);
        Path updated = dir.resolve("updated.exe");
        Path untouched = dir.resolve("untouched.exe");
        Files.write(updated, original);
        Files.write(untouched, original);

        PatchStore store = new PatchStore(dir.resolve("state.json"));
        Patcher patcher = new Patcher(store);
        AspectRatio target = new AspectRatio(3440, 1440);
        for (Path f : new Path[]{updated, untouched}) {
            patcher.apply("g", "Game", f, target, EnumSet.of(ValueFormat.FLOAT32), ProgressListener.NONE);
        }

        // оновлення гри повертає оригінальний вміст одного з файлів
        Files.write(updated, original);
        Files.setLastModifiedTime(updated, FileTime.fromMillis(System.currentTimeMillis() + 10_000));

        Path log = dir.resolve("reapply.log");
        ReapplyCommand.Result result = new ReapplyCommand(patcher, log).run();

        assertEquals(2, result.checked());
        assertEquals(1, result.reapplied());
        assertEquals(0, result.failed());
        assertFalse(result.needsAttention());
        assertEquals(Patcher.FileState.PATCHED, patcher.quickState(updated));
        assertTrue(Files.readString(log, StandardCharsets.UTF_8).contains("застосовано знову: 1"));
    }

    /** Бібліотеку Steam перенесли з C на F: запис указує на старий шлях, але гру знайдено за AppID. */
    @Test
    void findsGameMovedToAnotherLibrary() throws Exception {
        byte[] original = new byte[10_000];
        System.arraycopy(ValueFormat.FLOAT32.encode(AspectRatio.STANDARD), 0, original, 500, 4);
        Path oldDir = dir.resolve("C/Steam/steamapps/common/The Witcher 3");
        Path oldExe = oldDir.resolve("bin/x64_dx12/witcher3.exe");
        Files.createDirectories(oldExe.getParent());
        Files.write(oldExe, original);
        // однойменний файл в іншій підпапці — не можна сплутати
        Files.createDirectories(oldDir.resolve("bin/x64"));
        Files.write(oldDir.resolve("bin/x64/witcher3.exe"), original);

        PatchStore store = new PatchStore(dir.resolve("state.json"));
        Patcher patcher = new Patcher(store);
        patcher.apply("steam:292030", "The Witcher 3", oldExe, new AspectRatio(3440, 1440),
                EnumSet.of(ValueFormat.FLOAT32), ProgressListener.NONE);

        // перенесення: уся тека гри разом із резервною копією
        Path newDir = dir.resolve("F/SteamLibrary/steamapps/common/The Witcher 3");
        Files.createDirectories(newDir.getParent());
        Files.move(oldDir, newDir);
        Path newExe = newDir.resolve("bin/x64_dx12/witcher3.exe");
        // і гра оновилась
        Files.write(newExe, original);
        Files.setLastModifiedTime(newExe, FileTime.fromMillis(System.currentTimeMillis() + 10_000));

        Game witcher = new Game(GameSource.STEAM, "292030", "The Witcher 3", newDir);
        ReapplyCommand.Result result = new ReapplyCommand(patcher, dir.resolve("reapply.log"),
                () -> List.of(witcher)).run();

        assertEquals(1, result.checked());
        assertEquals(1, result.reapplied());
        PatchRecord record = store.find(newExe).orElseThrow();
        assertEquals(Patcher.backupPath(newExe).toAbsolutePath().normalize().toString(), record.backupFile());
        assertEquals(Patcher.FileState.PATCHED, patcher.quickState(newExe));
        assertTrue(new PatchStore(dir.resolve("state.json")).find(newExe).isPresent(), "новий шлях збережено");
    }
}
