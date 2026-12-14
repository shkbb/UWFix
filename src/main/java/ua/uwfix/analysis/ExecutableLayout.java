package ua.uwfix.analysis;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Будова виконуваного файлу: на які секції він поділений. Секції бувають двох видів:
 * <ul>
 *   <li><b>код</b> ({@code .text}) — інструкції процесора;</li>
 *   <li><b>дані</b> ({@code .rdata}, {@code .data}, {@code .rodata}) — константи, таблиці, рядки.</li>
 * </ul>
 * Це важливо для заміни 16:9: число в коді — зазвичай присвоєння конкретному об'єкту
 * (наприклад, камері катсцени), а число в таблиці даних може використовуватись де завгодно,
 * зокрема інтерфейсом.
 * <p>
 * Підтримуються формати PE (Windows) і ELF (Linux), читаються лише заголовки — кілька кілобайтів.
 */
public final class ExecutableLayout {

    /**
     * Секція файлу.
     *
     * @param name           назва (.text, .rdata…)
     * @param fileOffset     де секція починається у файлі
     * @param fileSize       скільки байтів секції записано у файлі
     * @param virtualAddress адреса секції в пам'яті відносно початку програми (RVA)
     * @param executable     чи містить секція код
     */
    public record Section(String name, long fileOffset, long fileSize, long virtualAddress, boolean executable) {

        public boolean contains(long offset) {
            return offset >= fileOffset && offset < fileOffset + fileSize;
        }
    }

    /** IMAGE_SCN_CNT_CODE і IMAGE_SCN_MEM_EXECUTE з таблиці секцій PE. */
    private static final int PE_CODE = 0x20;
    private static final int PE_EXECUTE = 0x20000000;
    /** SHF_EXECINSTR — прапорець секції з кодом у ELF; SHT_NOBITS — секція без даних у файлі (.bss). */
    private static final long ELF_EXECINSTR = 0x4;
    private static final int ELF_NOBITS = 8;
    /** Більше секцій у справжніх програмах не буває — захист від пошкоджених заголовків. */
    private static final int MAX_SECTIONS = 4096;

    private final BinaryFormat format;
    private final List<Section> sections;
    private final boolean is64;
    private final long imageBase;

    private ExecutableLayout(BinaryFormat format, List<Section> sections, boolean is64, long imageBase) {
        this.format = format;
        this.sections = List.copyOf(sections);
        this.is64 = is64;
        this.imageBase = imageBase;
    }

    /**
     * 64-бітна програма. Код x64 звертається до даних відносно адреси наступної інструкції
     * ({@code [rip+disp32]}), 32-бітний — за повною адресою (база образу + RVA).
     */
    public boolean is64() {
        return is64;
    }

    /** Адреса, за якою Windows завантажує програму (для ELF — 0: адреси секцій уже повні). */
    public long imageBase() {
        return imageBase;
    }

    public BinaryFormat format() {
        return format;
    }

    public List<Section> sections() {
        return sections;
    }

    /** Будова невідома (не PE і не ELF, або заголовки пошкоджені). */
    public static ExecutableLayout unknown() {
        return new ExecutableLayout(BinaryFormat.OTHER, List.of(), false, 0);
    }

    public Optional<Section> sectionAt(long offset) {
        return sections.stream().filter(s -> s.contains(offset)).findFirst();
    }

    /** Адреса в пам'яті відносно початку програми (RVA) — так місце показують дизасемблери. */
    public Optional<Long> rva(long offset) {
        return sectionAt(offset).map(s -> s.virtualAddress() + (offset - s.fileOffset()));
    }

    // ------------------------------------------------------------------ читання

    public static ExecutableLayout read(Path file) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            return read(channel);
        } catch (IOException | RuntimeException e) {
            return unknown();
        }
    }

    static ExecutableLayout read(FileChannel channel) throws IOException {
        byte[] head = new byte[4];
        int n = readAt(channel, 0, head);
        return switch (BinaryFormat.of(head, n)) {
            case PE -> readPe(channel);
            case ELF -> readElf(channel);
            case OTHER -> unknown();
        };
    }

    /**
     * PE: у DOS-заголовку за зміщенням 0x3C — де починається «PE\0\0»; далі заголовок COFF
     * (кількість секцій, розмір необов'язкового заголовка), після них — таблиця секцій по 40 байтів.
     */
    private static ExecutableLayout readPe(FileChannel channel) throws IOException {
        long peOffset = Integer.toUnsignedLong(le(channel, 0x3C, 4).getInt());
        ByteBuffer coff = le(channel, peOffset, 24);
        if (coff.getInt(0) != 0x00004550) { // «PE\0\0»
            return unknown();
        }
        int count = Short.toUnsignedInt(coff.getShort(6));
        int optionalSize = Short.toUnsignedInt(coff.getShort(20));
        if (count > MAX_SECTIONS) {
            return unknown();
        }
        // необов'язковий заголовок: 0x10B — PE32 (база образу 4 байти за +28), 0x20B — PE32+ (8 байтів за +24)
        boolean is64 = false;
        long imageBase = 0;
        if (optionalSize >= 32) {
            ByteBuffer optional = le(channel, peOffset + 24, 32);
            int magic = Short.toUnsignedInt(optional.getShort(0));
            is64 = magic == 0x20B;
            imageBase = is64 ? optional.getLong(24) : Integer.toUnsignedLong(optional.getInt(28));
        }
        long table = peOffset + 24 + optionalSize;
        ByteBuffer all = le(channel, table, count * 40);
        List<Section> sections = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int base = i * 40;
            byte[] nameBytes = new byte[8];
            all.get(base, nameBytes);
            long virtualAddress = Integer.toUnsignedLong(all.getInt(base + 12));
            long rawSize = Integer.toUnsignedLong(all.getInt(base + 16));
            long rawOffset = Integer.toUnsignedLong(all.getInt(base + 20));
            int characteristics = all.getInt(base + 36);
            boolean code = (characteristics & (PE_CODE | PE_EXECUTE)) != 0;
            sections.add(new Section(cString(nameBytes), rawOffset, rawSize, virtualAddress, code));
        }
        return new ExecutableLayout(BinaryFormat.PE, sections, is64, imageBase);
    }

    /**
     * ELF: у заголовку — де лежить таблиця секцій, скільки їх і яка з них зберігає назви (.shstrtab).
     * Розмір полів залежить від класу файлу: 32 чи 64 біти.
     */
    private static ExecutableLayout readElf(FileChannel channel) throws IOException {
        ByteBuffer ident = le(channel, 0, 64);
        boolean is64 = ident.get(4) == 2;
        if (ident.get(5) != 1) {
            return unknown(); // big-endian — у x86 не трапляється
        }
        long shoff = is64 ? ident.getLong(0x28) : Integer.toUnsignedLong(ident.getInt(0x20));
        int entSize = Short.toUnsignedInt(ident.getShort(is64 ? 0x3A : 0x2E));
        int count = Short.toUnsignedInt(ident.getShort(is64 ? 0x3C : 0x30));
        int namesIndex = Short.toUnsignedInt(ident.getShort(is64 ? 0x3E : 0x32));
        if (shoff == 0 || count == 0 || count > MAX_SECTIONS || entSize < (is64 ? 64 : 40)) {
            return unknown();
        }
        ByteBuffer table = le(channel, shoff, count * entSize);

        record Raw(int nameOffset, int type, long flags, long addr, long offset, long size) {
        }
        List<Raw> raws = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int b = i * entSize;
            if (is64) {
                raws.add(new Raw(table.getInt(b), table.getInt(b + 4), table.getLong(b + 8),
                        table.getLong(b + 16), table.getLong(b + 24), table.getLong(b + 32)));
            } else {
                raws.add(new Raw(table.getInt(b), table.getInt(b + 4), Integer.toUnsignedLong(table.getInt(b + 8)),
                        Integer.toUnsignedLong(table.getInt(b + 12)), Integer.toUnsignedLong(table.getInt(b + 16)),
                        Integer.toUnsignedLong(table.getInt(b + 20))));
            }
        }
        byte[] names = new byte[0];
        if (namesIndex < raws.size()) {
            Raw strtab = raws.get(namesIndex);
            if (strtab.size() > 0 && strtab.size() < 16 * 1024 * 1024) {
                names = new byte[(int) strtab.size()];
                readAt(channel, strtab.offset(), names);
            }
        }
        List<Section> sections = new ArrayList<>();
        for (Raw r : raws) {
            if (r.type() == ELF_NOBITS || r.size() == 0 || r.type() == 0) {
                continue;
            }
            String name = r.nameOffset() >= 0 && r.nameOffset() < names.length
                    ? cString(names, r.nameOffset()) : "";
            sections.add(new Section(name, r.offset(), r.size(), r.addr(), (r.flags() & ELF_EXECINSTR) != 0));
        }
        return new ExecutableLayout(BinaryFormat.ELF, sections, is64, 0);
    }

    // ------------------------------------------------------------------ допоміжне

    private static ByteBuffer le(FileChannel channel, long offset, int length) throws IOException {
        byte[] bytes = new byte[length];
        if (readAt(channel, offset, bytes) < length) {
            throw new IOException("Заголовок обрізано");
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    static int readAt(FileChannel channel, long offset, byte[] target) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(target);
        long position = offset;
        while (buffer.hasRemaining()) {
            int n = channel.read(buffer, position);
            if (n < 0) {
                break;
            }
            position += n;
        }
        return buffer.position();
    }

    private static String cString(byte[] bytes) {
        return cString(bytes, 0);
    }

    private static String cString(byte[] bytes, int from) {
        int end = from;
        while (end < bytes.length && bytes[end] != 0) {
            end++;
        }
        return new String(bytes, from, end - from, StandardCharsets.US_ASCII);
    }
}
