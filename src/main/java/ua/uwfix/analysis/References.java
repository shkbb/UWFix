package ua.uwfix.analysis;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Хто в коді читає дані: шукає інструкції, які звертаються до заданих місць напряму.
 * <ul>
 *   <li><b>x64</b>: дані адресуються відносно наступної інструкції — {@code [rip+disp32]}. Байт ModRM
 *       такої інструкції має mod=00 і rm=101 ({@code (modrm & 0xC7) == 0x05}), за ним — 4 байти зміщення.
 *       Адреса = адреса кінця інструкції + зміщення. Після зміщення може йти ще безпосередній операнд
 *       (0, 1 або 4 байти), тому перевіряємо всі три варіанти;</li>
 *   <li><b>x86</b>: у коді записана повна адреса — база образу + RVA (для ELF — віртуальна адреса).</li>
 * </ul>
 * Приклад з The Witcher 3: {@code C5 FA 10 0D 85 C1 7F 01} — {@code vmovss xmm1, [rip+0x017FC185]}.
 * Це перевірка без повного дизасемблювання, тож можливі поодинокі випадкові збіги; але константу, яку
 * справді використовують, читає хоча б одна інструкція, а елемент масиву — жодна.
 */
final class References {

    /** Варіанти довжини безпосереднього операнда після зміщення. */
    private static final int[] TRAILING_IMMEDIATE = {0, 1, 4};
    /** Секції коду більшого розміру не читаємо (захист пам'яті). */
    private static final long MAX_SECTION = 512L * 1024 * 1024;

    private References() {
    }

    /**
     * @param offsets зміщення місць у файлі
     * @return для кожного зміщення — скільки інструкцій читають це місце напряму
     */
    static Map<Long, Integer> count(FileChannel channel, ExecutableLayout layout, List<Long> offsets)
            throws IOException {
        // адреса (RVA або віртуальна) → зміщення у файлі
        Map<Long, Long> byAddress = new HashMap<>();
        for (long offset : offsets) {
            layout.rva(offset).ifPresent(rva -> byAddress.put(rva, offset));
        }
        Map<Long, Integer> result = new HashMap<>();
        for (long offset : offsets) {
            result.put(offset, 0);
        }
        if (byAddress.isEmpty()) {
            return Map.of();
        }
        for (ExecutableLayout.Section code : layout.sections()) {
            if (!code.executable() || code.fileSize() <= 0 || code.fileSize() > MAX_SECTION) {
                continue;
            }
            byte[] bytes = new byte[(int) code.fileSize()];
            int read = ExecutableLayout.readAt(channel, code.fileOffset(), bytes);
            ByteBuffer b = ByteBuffer.wrap(bytes, 0, read).order(ByteOrder.LITTLE_ENDIAN);
            if (layout.is64()) {
                scanRipRelative(b, read, code.virtualAddress(), byAddress, result);
            } else {
                scanAbsolute(b, read, layout.format() == BinaryFormat.PE ? layout.imageBase() : 0, byAddress, result);
            }
        }
        return result;
    }

    private static void scanRipRelative(ByteBuffer b, int length, long sectionAddress,
                                        Map<Long, Long> byAddress, Map<Long, Integer> result) {
        for (int p = 1; p + 4 <= length; p++) {
            if ((b.get(p - 1) & 0xC7) != 0x05) {
                continue;
            }
            long disp = b.getInt(p);
            for (int extra : TRAILING_IMMEDIATE) {
                long next = sectionAddress + p + 4 + extra;
                Long offset = byAddress.get(next + disp);
                if (offset != null) {
                    result.merge(offset, 1, Integer::sum);
                    break; // одна інструкція — одне звертання
                }
            }
        }
    }

    private static void scanAbsolute(ByteBuffer b, int length, long base,
                                     Map<Long, Long> byAddress, Map<Long, Integer> result) {
        for (int p = 0; p + 4 <= length; p++) {
            long address = Integer.toUnsignedLong(b.getInt(p)) - base;
            Long offset = byAddress.get(address);
            if (offset != null) {
                result.merge(offset, 1, Integer::sum);
            }
        }
    }
}
