package ua.uwfix.patch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ua.uwfix.analysis.MatchKind;
import ua.uwfix.analysis.MatchLocation;
import ua.uwfix.model.AspectRatio;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.search.FileScanner;
import ua.uwfix.testing.SyntheticPe;
import ua.uwfix.util.ProgressListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Заміна лише вибраних місць: автоматичний вибір, ручний вибір, профіль гри, оновлення гри. */
class PatcherSelectionTest {

    private static final AspectRatio UW = new AspectRatio(3440, 1440);
    private static final byte[] F16_9 = ValueFormat.FLOAT32.encode(AspectRatio.STANDARD);
    private static final byte[] F_UW = ValueFormat.FLOAT32.encode(UW);
    private static final Set<ValueFormat> FLOAT = EnumSet.of(ValueFormat.FLOAT32);
    private static final String GAME = "steam:292030";

    @TempDir
    Path dir;

    private Path exe;
    private byte[] original;
    private PatchStore store;
    private Patcher patcher;

    @BeforeEach
    void setUp() throws IOException {
        original = SyntheticPe.witcherLike();
        exe = dir.resolve("bin/x64_dx12/witcher3.exe");
        Files.createDirectories(exe.getParent());
        Files.write(exe, original);
        store = new PatchStore(dir.resolve("state.json"));
        patcher = new Patcher(store, new FileScanner());
    }

    @Test
    void byDefaultTheArrayIsLeftAlone() throws Exception {
        Patcher.PatchOutcome outcome = apply(Selection.auto());

        assertEquals(2, outcome.replaced());
        assertEquals(1, outcome.skipped());
        assertValue(SyntheticPe.CODE_HIT, F_UW);
        assertValue(SyntheticPe.TABLE_HIT, F16_9);
        assertValue(SyntheticPe.CONST_HIT, F_UW);
        PatchRecord record = store.find(exe).orElseThrow();
        assertEquals("AUTO", record.selection());
        assertEquals(2, record.signatures().size());
    }

    @Test
    void customChoiceIsAppliedAndRememberedAsProfile() throws Exception {
        apply(Selection.custom(Set.of((long) SyntheticPe.CODE_HIT, (long) SyntheticPe.TABLE_HIT)));
        assertValue(SyntheticPe.TABLE_HIT, F_UW);
        assertEquals("CUSTOM", store.find(exe).orElseThrow().selection());

        // інший варіант поверх першого: спершу повертається оригінал
        apply(Selection.custom(Set.of((long) SyntheticPe.CONST_HIT)));
        assertValue(SyntheticPe.CODE_HIT, F16_9);
        assertValue(SyntheticPe.TABLE_HIT, F16_9);
        assertValue(SyntheticPe.CONST_HIT, F_UW);

        // після відновлення профіль лишається, і звичайне «Виправити» бере його
        patcher.restore(exe, ProgressListener.NONE);
        assertArrayEquals(original, Files.readAllBytes(exe));
        apply(Selection.auto());
        assertEquals("PROFILE", store.find(exe).orElseThrow().selection());
        assertValue(SyntheticPe.CONST_HIT, F_UW);
        assertValue(SyntheticPe.CODE_HIT, F16_9);

        // «Автоматично» забуває профіль
        apply(Selection.reset());
        assertNull(store.profile(Patcher.profileKey(GAME, exe)));
        assertValue(SyntheticPe.CODE_HIT, F_UW);
        assertValue(SyntheticPe.TABLE_HIT, F16_9);
        assertValue(SyntheticPe.CONST_HIT, F_UW);
    }

    @Test
    void reapplyAfterGameUpdateFindsTheSamePlacesBySignature() throws Exception {
        apply(Selection.custom(Set.of((long) SyntheticPe.TABLE_HIT)));
        // «оновлення гри»: новий файл, усе зсунуто на 32 байти
        byte[] updated = new byte[original.length + 32];
        System.arraycopy(original, 0, updated, 32, original.length);
        Files.write(exe, updated);
        Files.setLastModifiedTime(exe, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));

        Patcher.PatchOutcome outcome = patcher.reapply(store.find(exe).orElseThrow(), ProgressListener.NONE);
        assertEquals(1, outcome.replaced());
        assertValue(SyntheticPe.TABLE_HIT + 32, F_UW);
        assertValue(SyntheticPe.CODE_HIT + 32, F16_9);
    }

    @Test
    void locationsOfPatchedFileComeFromTheBackup() throws Exception {
        apply(Selection.auto());
        List<MatchLocation> locations = patcher.locations(exe, FLOAT);
        assertEquals(List.of(MatchKind.CODE_STORE, MatchKind.DATA_TABLE, MatchKind.DATA_LOADED),
                locations.stream().map(MatchLocation::kind).toList());
        assertEquals(Set.of((long) SyntheticPe.CODE_HIT, (long) SyntheticPe.CONST_HIT),
                patcher.defaultSelection(GAME, exe, locations));
    }

    @Test
    void nothingChosenLeavesFileUntouched() throws Exception {
        Patcher.PatchOutcome outcome = apply(Selection.custom(Set.of()));
        assertEquals(0, outcome.replaced());
        assertEquals(3, outcome.skipped());
        assertArrayEquals(original, Files.readAllBytes(exe));
        assertEquals(Patcher.FileState.ORIGINAL, patcher.quickState(exe));
    }

    private Patcher.PatchOutcome apply(Selection selection) throws Exception {
        return patcher.apply(GAME, "The Witcher 3", exe, UW, FLOAT, selection, ProgressListener.NONE);
    }

    private void assertValue(int offset, byte[] expected) throws IOException {
        byte[] bytes = Files.readAllBytes(exe);
        assertArrayEquals(expected, Arrays.copyOfRange(bytes, offset, offset + 4), "зміщення 0x" + Integer.toHexString(offset));
    }
}
