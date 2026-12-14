package ua.uwfix.analysis;

import ua.uwfix.model.ValueFormat;

import java.util.List;

/**
 * Одне місце у файлі, де знайдено 16:9.
 *
 * @param offset    зміщення від початку файлу
 * @param format    формат числа (float або double)
 * @param kind      що це за місце
 * @param section   назва секції (.text, .rdata…) або порожній рядок
 * @param rva       адреса в пам'яті відносно початку програми або {@code null}
 * @param before    до 8 байтів перед числом (hex)
 * @param after     до 8 байтів після числа (hex)
 * @param neighbors сусідні числа того самого формату (по два з кожного боку), саме число — посередині;
 *                  {@code null} там, де сусіда немає
 * @param references скільки інструкцій коду читають це місце напряму; −1 — невідомо
 */
public record MatchLocation(long offset, ValueFormat format, MatchKind kind, String section, Long rva,
                            String before, String after, List<Double> neighbors, int references) {

    /**
     * «Підпис» місця: байти навколо числа. За ним те саме місце впізнається в іншому файлі —
     * наприклад, після оновлення гри, коли зміщення вже інші, або у збереженому профілі гри.
     */
    public String signature() {
        return before + "|" + format.name() + "|" + after;
    }
}
