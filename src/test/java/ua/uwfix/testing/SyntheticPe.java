package ua.uwfix.testing;

import ua.uwfix.model.AspectRatio;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.search.Hex;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Синтетичний файл Windows (PE), у якому 16:9 розставлено так само, як у witcher3.exe:
 * присвоєння в коді, таблиця схожих чисел і окрема константа серед «круглих» чисел.
 */
public final class SyntheticPe {

    public static final int TEXT = 0x400;
    public static final int RDATA = 0x1400;
    public static final int SECTION_SIZE = 0x1000;

    /** mov dword [rbx+0x138], 16/9 — камера катсцени. */
    public static final int CODE_HIT = TEXT + 0x100;
    /** Таблиця 1.80, 1.79, 16/9, 1.765, 1.753 — нею користується інтерфейс. */
    public static final int TABLE_HIT = RDATA + 0x100;
    /** 16/9 серед 0.5, 1.0, 2.0, 0.25. */
    public static final int CONST_HIT = RDATA + 0x400;

    private SyntheticPe() {
    }

    public static byte[] witcherLike() {
        ByteBuffer b = ByteBuffer.allocate(RDATA + SECTION_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        b.put(0, (byte) 'M').put(1, (byte) 'Z').putInt(0x3C, 0x80);
        b.putInt(0x80, 0x00004550).putShort(0x86, (short) 2).putShort(0x94, (short) 0xF0);
        int table = 0x80 + 24 + 0xF0;
        section(b, table, ".text", 0x1000, TEXT, 0x60000020);
        section(b, table + 40, ".rdata", 0x2000, RDATA, 0x40000040);

        put(b, CODE_HIT - 6, Hex.parse("C7 83 38 01 00 00"));
        put(b, CODE_HIT, ValueFormat.FLOAT32.encode(AspectRatio.STANDARD));
        put(b, CODE_HIT + 4, Hex.parse("C6 83 3C 01 00 00 01"));
        floats(b, TABLE_HIT - 8, 1.8f, 1.79f, (float) (16.0 / 9), 1.765f, 1.753f);
        floats(b, CONST_HIT - 8, 0.5f, 1.0f, (float) (16.0 / 9), 2.0f, 0.25f);
        return b.array();
    }

    private static void section(ByteBuffer b, int at, String name, int rva, int raw, int characteristics) {
        put(b, at, name.getBytes(StandardCharsets.US_ASCII));
        b.putInt(at + 8, SECTION_SIZE).putInt(at + 12, rva).putInt(at + 16, SECTION_SIZE).putInt(at + 20, raw)
                .putInt(at + 36, characteristics);
    }

    private static void floats(ByteBuffer b, int at, float... values) {
        for (int i = 0; i < values.length; i++) {
            b.putFloat(at + i * 4, values[i]);
        }
    }

    public static void put(ByteBuffer b, int at, byte[] bytes) {
        for (int i = 0; i < bytes.length; i++) {
            b.put(at + i, bytes[i]);
        }
    }
}
