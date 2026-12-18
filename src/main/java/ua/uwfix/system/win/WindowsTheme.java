package ua.uwfix.system.win;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import ua.uwfix.system.Os;

/**
 * Темна рамка вікна в кольорах програми — засобами самої Windows (DWM, Desktop Window Manager).
 * <p>
 * Вікно лишається звичайним вікном Windows: перетягування, прилипання до країв (Snap),
 * заокруглені кути й кнопки заголовка працюють як у будь-якої програми. Змінюються лише кольори
 * через {@code DwmSetWindowAttribute}:
 * <ul>
 *   <li>{@code DWMWA_USE_IMMERSIVE_DARK_MODE} (20; у ранніх збірках Windows 10 — 19) — темний заголовок;</li>
 *   <li>{@code DWMWA_CAPTION_COLOR} (35), {@code DWMWA_TEXT_COLOR} (36), {@code DWMWA_BORDER_COLOR} (34) —
 *       колір заголовка, тексту й рамки (Windows 11);</li>
 *   <li>{@code DWMWA_WINDOW_CORNER_PREFERENCE} (33) = {@code DWMWCP_ROUND} — заокруглені кути.</li>
 * </ul>
 * Функції Windows викликаються через JNA. На старіших Windows непідтримувані атрибути просто
 * ігноруються, на Linux клас нічого не робить — рамку малює віконний менеджер.
 */
public final class WindowsTheme {

    /** Колір заголовка — як лівий край шапки програми (#1A1E26). */
    static final int CAPTION = rgb(0x1A, 0x1E, 0x26);
    /** Колір тексту заголовка (#E7E9EE). */
    static final int TEXT = rgb(0xE7, 0xE9, 0xEE);
    /** Колір рамки (#2C323D). */
    static final int BORDER = rgb(0x2C, 0x32, 0x3D);

    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE_OLD = 19;
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;
    private static final int DWMWCP_ROUND = 2;

    /** Функції з dwmapi.dll. */
    public interface Dwmapi extends Library {
        int DwmSetWindowAttribute(Pointer hwnd, int attribute, IntByReference value, int size);
    }

    /** Функції з user32.dll. */
    public interface User32 extends Library {
        /** Активне вікно потоку, що викликає, — у JavaFX це потік інтерфейсу, тобто наше вікно. */
        Pointer GetActiveWindow();
    }

    private static Dwmapi dwm;
    private static User32 user32;
    private static boolean unavailable;

    private WindowsTheme() {
    }

    /**
     * Фарбує активне вікно програми. Викликати з потоку JavaFX одразу після показу вікна
     * (воно тоді активне). Помилки ігноруються: у гіршому разі рамка лишиться стандартною.
     */
    public static void applyToActiveWindow() {
        if (!Os.isWindows() || !load()) {
            return;
        }
        try {
            Pointer hwnd = user32.GetActiveWindow();
            if (hwnd == null) {
                return;
            }
            set(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE_OLD, 1);
            set(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, 1);
            set(hwnd, DWMWA_CAPTION_COLOR, CAPTION);
            set(hwnd, DWMWA_TEXT_COLOR, TEXT);
            set(hwnd, DWMWA_BORDER_COLOR, BORDER);
            set(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_ROUND);
        } catch (RuntimeException | LinkageError e) {
            unavailable = true;
        }
    }

    private static void set(Pointer hwnd, int attribute, int value) {
        dwm.DwmSetWindowAttribute(hwnd, attribute, new IntByReference(value), 4);
    }

    private static synchronized boolean load() {
        if (unavailable) {
            return false;
        }
        if (dwm == null) {
            try {
                dwm = Native.load("dwmapi", Dwmapi.class);
                user32 = Native.load("user32", User32.class);
            } catch (RuntimeException | LinkageError e) {
                unavailable = true; // немає dwmapi (дуже стара Windows) або JNA не завантажилась
                return false;
            }
        }
        return true;
    }

    /** COLORREF у Windows — це 0x00BBGGRR: синій у старшому байті, червоний — у молодшому. */
    static int rgb(int r, int g, int b) {
        return (b << 16) | (g << 8) | r;
    }
}
