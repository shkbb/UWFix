package ua.uwfix.analysis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ua.uwfix.model.AspectRatio;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.search.Hex;
import ua.uwfix.testing.SyntheticPe;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Розбір секцій PE/ELF і класифікація місць 16:9 — на синтетичних файлах, зібраних як у The Witcher 3. */
class MatchInspectorTest {

    private static final byte[] F16_9 = ValueFormat.FLOAT32.encode(AspectRatio.STANDARD);

    private static final int CODE_HIT = SyntheticPe.CODE_HIT;
    private static final int TABLE_HIT = SyntheticPe.TABLE_HIT;
    private static final int CONST_HIT = SyntheticPe.CONST_HIT;

    @TempDir
    Path dir;

    @Test
    void readsPeSections() throws IOException {
        ExecutableLayout layout = ExecutableLayout.read(witcherLikePe());
        assertEquals(BinaryFormat.PE, layout.format());
        assertEquals(List.of(".text", ".rdata"), layout.sections().stream().map(ExecutableLayout.Section::name).toList());
        assertTrue(layout.sectionAt(CODE_HIT).orElseThrow().executable());
        assertFalse(layout.sectionAt(TABLE_HIT).orElseThrow().executable());
        assertEquals(0x1000L + 0x100, layout.rva(CODE_HIT).orElseThrow());
        assertEquals(0x2000L + 0x400, layout.rva(CONST_HIT).orElseThrow());
    }

    @Test
    void classifiesWitcherLikeHits() throws IOException {
        List<MatchLocation> locations = inspect(witcherLikePe(), CODE_HIT, TABLE_HIT, CONST_HIT);

        assertEquals(List.of(MatchKind.CODE_STORE, MatchKind.DATA_TABLE, MatchKind.DATA_LOADED),
                locations.stream().map(MatchLocation::kind).toList());
        assertEquals(List.of(-1, 0, 2), locations.stream().map(MatchLocation::references).toList());
        assertTrue(ExecutableLayout.read(witcherLikePe()).is64());
        assertEquals(".text", locations.get(0).section());
        assertTrue(locations.get(0).before().endsWith("C78338010000"), "… mov dword [rbx+0x138]");
        assertEquals(5, locations.get(1).neighbors().size());
        assertEquals(1.7777777, locations.get(1).neighbors().get(2), 1e-6);
        // автоматично — присвоєння в коді і константа, але не масив (як перевірено у The Witcher 3)
        assertEquals(Set.of((long) CODE_HIT, (long) CONST_HIT), MatchInspector.autoSelect(locations));
    }

    @Test
    void withoutCodeTheConstantIsChosenNotTheTable() throws IOException {
        List<MatchLocation> locations = inspect(witcherLikePe(), TABLE_HIT, CONST_HIT);
        assertEquals(Set.of((long) CONST_HIT), MatchInspector.autoSelect(locations));
        // лише таблиця — патчимо її, як і раніше (інакше фікс би не працював зовсім)
        assertEquals(Set.of((long) TABLE_HIT), MatchInspector.autoSelect(inspect(witcherLikePe(), TABLE_HIT)));
    }

    @Test
    void signaturesFindTheSamePlaceAfterUpdate() throws IOException {
        List<MatchLocation> before = inspect(witcherLikePe(), CODE_HIT, TABLE_HIT, CONST_HIT);
        String saved = before.get(1).signature();
        // «оновлена» гра: ті самі байти, але все зсунуто на 16
        byte[] shifted = new byte[16 + (int) Files.size(witcherLikePe())];
        System.arraycopy(Files.readAllBytes(witcherLikePe()), 0, shifted, 16, shifted.length - 16);
        Path updated = dir.resolve("updated.bin");
        Files.write(updated, shifted);
        List<MatchLocation> after = MatchInspector.inspect(updated, List.of(
                new MatchInspector.Hit(TABLE_HIT + 16, ValueFormat.FLOAT32),
                new MatchInspector.Hit(CONST_HIT + 16, ValueFormat.FLOAT32)));
        assertEquals(Set.of((long) TABLE_HIT + 16), MatchInspector.bySignatures(after, List.of(saved)));
    }

    /** Без даних про звертання — запасна ознака за сусідніми числами. */
    @Test
    void neighboursAreOnlyAFallback() {
        byte[] w = new byte[40];
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(w).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        float[] values = {1.8f, 1.79f, (float) (16.0 / 9), 1.765f, 1.753f};
        for (int i = 0; i < values.length; i++) {
            b.putFloat(8 + i * 4, values[i]);
        }
        ExecutableLayout.Section rdata = new ExecutableLayout.Section(".rdata", 0, 100, 0, false);
        assertEquals(MatchKind.DATA_TABLE, MatchInspector.classify(w, 16, ValueFormat.FLOAT32, BinaryFormat.PE, rdata, -1));
        assertEquals(MatchKind.DATA_LOADED, MatchInspector.classify(w, 16, ValueFormat.FLOAT32, BinaryFormat.PE, rdata, 3));
        assertEquals(MatchKind.DATA_TABLE, MatchInspector.classify(w, 16, ValueFormat.FLOAT32, BinaryFormat.PE, rdata, 0));
    }

    @Test
    void recognisesInstructionEncodings() {
        assertTrue(imm("C7 83 38 01 00 00"));         // mov dword [rbx+0x138], imm32 (disp32)
        assertTrue(imm("C7 43 10"));                  // mov dword [rbx+0x10], imm32 (disp8)
        assertTrue(imm("C7 44 24 30"));               // mov dword [rsp+0x30], imm32 (SIB + disp8)
        assertTrue(imm("C7 05 10 20 30 40"));         // mov dword [rip+…], imm32
        assertTrue(imm("41 B8"));                     // mov r8d, imm32
        assertTrue(imm("22"));                        // .NET ldc.r4
        assertFalse(imm("C7 4B 10"), "reg ≠ 0 — це не mov");
        assertFalse(imm("90 90 90"));
        assertFalse(imm("F3 0F 10 05 10 20 30"), "movss — читання з пам'яті, число лежить деінде");
    }

    @Test
    void ratioLikeNumbers() {
        assertTrue(MatchInspector.isRatioLike(1.7777777));
        assertTrue(MatchInspector.isRatioLike(1.3333333));
        assertTrue(MatchInspector.isRatioLike(2.3888888));
        assertFalse(MatchInspector.isRatioLike(1.5), "кругле число");
        assertFalse(MatchInspector.isRatioLike(2.0));
        assertFalse(MatchInspector.isRatioLike(0.5));
        assertFalse(MatchInspector.isRatioLike(Double.NaN));
    }

    @Test
    void elfSectionsAndUnknownFiles() throws IOException {
        Path elf = dir.resolve("game.x86_64");
        Files.write(elf, elf64());
        ExecutableLayout layout = ExecutableLayout.read(elf);
        assertEquals(BinaryFormat.ELF, layout.format());
        assertEquals(List.of(".text", ".rodata", ".shstrtab"),
                layout.sections().stream().map(ExecutableLayout.Section::name).toList());
        assertTrue(layout.sectionAt(0x100).orElseThrow().executable());
        assertFalse(layout.sectionAt(0x300).orElseThrow().executable());

        Path data = dir.resolve("data.bin");
        byte[] bytes = new byte[256];
        System.arraycopy(F16_9, 0, bytes, 100, 4);
        Files.write(data, bytes);
        assertEquals(MatchKind.UNKNOWN, inspect(data, 100).get(0).kind());
    }

    // ------------------------------------------------------------------ файли

    private List<MatchLocation> inspect(Path file, int... offsets) throws IOException {
        List<MatchInspector.Hit> hits = new java.util.ArrayList<>();
        for (int o : offsets) {
            hits.add(new MatchInspector.Hit(o, ValueFormat.FLOAT32));
        }
        return MatchInspector.inspect(file, hits);
    }

    private static boolean imm(String before) {
        byte[] prefix = Hex.parse(before);
        byte[] w = new byte[prefix.length + 4];
        System.arraycopy(prefix, 0, w, 0, prefix.length);
        System.arraycopy(F16_9, 0, w, prefix.length, 4);
        return MatchInspector.isImmediate(w, prefix.length, ValueFormat.FLOAT32);
    }

    private Path witcherLikePe() throws IOException {
        Path file = dir.resolve("witcher3.exe");
        if (!Files.exists(file)) {
            Files.write(file, SyntheticPe.witcherLike());
        }
        return file;
    }

    /** ELF64: .text (0x100, код), .rodata (0x300), .shstrtab з назвами. */
    private static byte[] elf64() {
        ByteBuffer b = ByteBuffer.allocate(0x800).order(ByteOrder.LITTLE_ENDIAN);
        SyntheticPe.put(b, 0, new byte[]{0x7F, 'E', 'L', 'F', 2, 1, 1});
        b.putLong(0x28, 0x600).putShort(0x3A, (short) 64).putShort(0x3C, (short) 4).putShort(0x3E, (short) 3);
        byte[] names = "\0.text\0.rodata\0.shstrtab\0".getBytes(StandardCharsets.US_ASCII);
        SyntheticPe.put(b, 0x500, names);
        // [0] — порожня секція
        elfSection(b, 0x600 + 64, 1, 1, 0x6, 0x401100, 0x100, 0x100);
        elfSection(b, 0x600 + 128, 7, 1, 0x2, 0x402300, 0x300, 0x100);
        elfSection(b, 0x600 + 192, 15, 3, 0, 0, 0x500, names.length);
        return b.array();
    }

    private static void elfSection(ByteBuffer b, int at, int name, int type, long flags, long addr, long off, long size) {
        b.putInt(at, name).putInt(at + 4, type).putLong(at + 8, flags).putLong(at + 16, addr)
                .putLong(at + 24, off).putLong(at + 32, size);
    }
}
