package ua.uwfix.analysis;

import ua.uwfix.model.ValueFormat;
import ua.uwfix.search.Hex;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Розглядає кожне знайдене 16:9 окремо: у якій секції воно лежить і як його використовує код.
 * <ul>
 *   <li><b>секція коду</b> — перевіряємо, чи число є частиною інструкції запису:
 *       {@code C7 /0} ({@code mov [пам'ять], imm32}), {@code B8+r} ({@code mov регістр, imm}),
 *       {@code ldc.r4/ldc.r8} у коді .NET (Unity Mono);</li>
 *   <li><b>секція даних</b> — рахуємо інструкції, які читають саме це місце: у 64-бітному коді це
 *       {@code [rip+disp32]} (ModRM з mod=00, rm=101), у 32-бітному — повна адреса (база образу + RVA).
 *       Є такі інструкції — це константа ({@link MatchKind#DATA_LOADED}); немає — елемент масиву,
 *       який читають за індексом від початку ({@link MatchKind#DATA_TABLE});</li>
 *   <li>якщо код прочитати не вдалося — запасна ознака: хоча б два з восьми сусідніх чисел теж схожі
 *       на співвідношення сторін (1.2–3.6, але не «круглі» 1.25, 1.5, 2.0…).</li>
 * </ul>
 */
public final class MatchInspector {

    private static final int CONTEXT = 8;
    private static final int WINDOW = 40;
    private static final int TABLE_NEIGHBORS = 4;
    private static final int TABLE_THRESHOLD = 2;

    /** Знайдене число: де і в якому форматі. */
    public record Hit(long offset, ValueFormat format) {
    }

    private MatchInspector() {
    }

    private static ExecutableLayout readLayout(FileChannel channel) {
        try {
            return ExecutableLayout.read(channel);
        } catch (IOException | RuntimeException e) {
            return ExecutableLayout.unknown();
        }
    }

    public static List<MatchLocation> inspect(Path file, Collection<Hit> hits) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            ExecutableLayout layout = readLayout(channel);
            Map<Long, Integer> references = Map.of();
            boolean anyData = hits.stream().anyMatch(h -> layout.sectionAt(h.offset())
                    .map(s -> !s.executable()).orElse(false));
            if (anyData) {
                try {
                    references = References.count(channel, layout, hits.stream().map(Hit::offset).toList());
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    references = Map.of(); // код не прочитали — залишиться запасна ознака
                }
            }
            List<MatchLocation> result = new ArrayList<>();
            for (Hit hit : hits) {
                result.add(inspect(channel, layout, hit, references.getOrDefault(hit.offset(), -1)));
            }
            result.sort((a, b) -> Long.compare(a.offset(), b.offset()));
            return result;
        }
    }

    private static MatchLocation inspect(FileChannel channel, ExecutableLayout layout, Hit hit, int references)
            throws IOException {
        int length = hit.format().size();
        long start = Math.max(0, hit.offset() - WINDOW);
        byte[] window = new byte[(int) (hit.offset() - start) + length + WINDOW];
        int read = ExecutableLayout.readAt(channel, start, window);
        window = Arrays.copyOf(window, read);
        int pos = (int) (hit.offset() - start);

        ExecutableLayout.Section section = layout.sectionAt(hit.offset()).orElse(null);
        MatchKind kind = classify(window, pos, hit.format(), layout.format(), section, references);
        return new MatchLocation(hit.offset(), hit.format(), kind,
                section == null ? "" : section.name(),
                layout.rva(hit.offset()).orElse(null),
                Hex.compact(Arrays.copyOfRange(window, Math.max(0, pos - CONTEXT), pos)),
                Hex.compact(Arrays.copyOfRange(window, Math.min(window.length, pos + length),
                        Math.min(window.length, pos + length + CONTEXT))),
                neighbors(window, pos, hit.format(), 2),
                section != null && section.executable() ? -1 : references);
    }

    /** @param references скільки інструкцій читають місце напряму; −1 — невідомо */
    static MatchKind classify(byte[] window, int pos, ValueFormat format, BinaryFormat fileFormat,
                              ExecutableLayout.Section section, int references) {
        if (fileFormat == BinaryFormat.OTHER || section == null) {
            return MatchKind.UNKNOWN;
        }
        if (section.executable()) {
            return isImmediate(window, pos, format) ? MatchKind.CODE_STORE : MatchKind.CODE_OTHER;
        }
        if (references > 0) {
            return MatchKind.DATA_LOADED;
        }
        if (references == 0) {
            return MatchKind.DATA_TABLE;
        }
        return looksLikeTable(window, pos, format) ? MatchKind.DATA_TABLE : MatchKind.DATA_CONSTANT;
    }

    // ------------------------------------------------------------------ код

    /** Чи є число безпосереднім операндом інструкції (воно записане в саму інструкцію). */
    static boolean isImmediate(byte[] w, int imm, ValueFormat format) {
        if (format == ValueFormat.FLOAT64) {
            // mov r64, imm64: REX.W (48–4F) + B8+r; .NET: ldc.r8
            return imm >= 2 && (w[imm - 1] & 0xF8) == 0xB8 && (w[imm - 2] & 0xF8) == 0x48
                    || imm >= 1 && (w[imm - 1] & 0xFF) == 0x23;
        }
        if (imm >= 1 && ((w[imm - 1] & 0xF8) == 0xB8 || (w[imm - 1] & 0xFF) == 0x22)) {
            return true; // mov r32, imm32 або .NET ldc.r4
        }
        // mov r/m32, imm32: C7 ModRM [SIB] [disp8/disp32] imm32, поле reg у ModRM = 0
        for (int disp : new int[]{0, 1, 4}) {
            for (int sib = 0; sib <= 1; sib++) {
                int modrmPos = imm - disp - sib - 1;
                if (modrmPos < 1 || (w[modrmPos - 1] & 0xFF) != 0xC7) {
                    continue;
                }
                int modrm = w[modrmPos] & 0xFF;
                int mod = modrm >> 6;
                int reg = (modrm >> 3) & 7;
                int rm = modrm & 7;
                if (reg != 0) {
                    continue;
                }
                int expectedSib = mod != 3 && rm == 4 ? 1 : 0;
                int expectedDisp = switch (mod) {
                    case 1 -> 1;
                    case 2 -> 4;
                    case 0 -> rm == 5 || (rm == 4 && sib == 1 && (w[modrmPos + 1] & 7) == 5) ? 4 : 0;
                    default -> 0;
                };
                if (sib == expectedSib && disp == expectedDisp) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ дані

    static boolean looksLikeTable(byte[] w, int pos, ValueFormat format) {
        int similar = 0;
        for (Double v : neighbors(w, pos, format, TABLE_NEIGHBORS)) {
            if (v != null && isRatioLike(v)) {
                similar++;
            }
        }
        // саме число теж потрапляє в перелік (посередині) — не рахуємо його
        return similar - 1 >= TABLE_THRESHOLD;
    }

    /** Схоже на співвідношення сторін: від 1.2 до 3.6, але не «кругле» число на кшталт 1.5 чи 2.0. */
    static boolean isRatioLike(double v) {
        if (!(v >= 1.2 && v <= 3.6)) {
            return false;
        }
        double quarters = v * 4;
        return Math.abs(quarters - Math.rint(quarters)) > 1e-4;
    }

    /** Числа навколо: {@code count} з кожного боку, саме число посередині. */
    static List<Double> neighbors(byte[] w, int pos, ValueFormat format, int count) {
        int size = format.size();
        List<Double> result = new ArrayList<>();
        for (int k = -count; k <= count; k++) {
            int at = pos + k * size;
            if (at < 0 || at + size > w.length) {
                result.add(null);
                continue;
            }
            ByteBuffer b = ByteBuffer.wrap(w, at, size).order(ByteOrder.LITTLE_ENDIAN);
            result.add(format == ValueFormat.FLOAT32 ? (double) b.getFloat() : b.getDouble());
        }
        return result;
    }

    // ------------------------------------------------------------------ вибір

    /**
     * Автоматичний вибір: усі місця з найкращим наявним пріоритетом ({@link MatchKind#priority()}).
     * Якщо в коді є присвоєння 16:9 — лише вони; якщо ні — окремі константи; таблиці — лише тоді,
     * коли більше нічого немає.
     */
    public static Set<Long> autoSelect(List<MatchLocation> locations) {
        int best = locations.stream().mapToInt(l -> l.kind().priority()).min().orElse(Integer.MAX_VALUE);
        Set<Long> chosen = new LinkedHashSet<>();
        for (MatchLocation l : locations) {
            if (l.kind().priority() == best) {
                chosen.add(l.offset());
            }
        }
        return chosen;
    }

    /** Місця, підписи яких є серед збережених (профіль гри або попередній вибір користувача). */
    public static Set<Long> bySignatures(List<MatchLocation> locations, Collection<String> signatures) {
        Set<String> wanted = Set.copyOf(signatures);
        Set<Long> chosen = new LinkedHashSet<>();
        for (MatchLocation l : locations) {
            if (wanted.contains(l.signature())) {
                chosen.add(l.offset());
            }
        }
        return chosen;
    }
}
