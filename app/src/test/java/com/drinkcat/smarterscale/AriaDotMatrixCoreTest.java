package com.drinkcat.smarterscale;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AriaDotMatrixCoreTest {

    private static final Map<Character, String[]> FONT = createFont();

    private static Map<Character, String[]> createFont() {
        Map<Character, String[]> m = new HashMap<>();
        m.put('0', new String[]{".XX.", "X..X", "X..X", "X..X", "X..X", "X..X", ".XX."});
        m.put('1', new String[]{".X.", "XX.", ".X.", ".X.", ".X.", ".X.", "XXX"});
        m.put('2', new String[]{".XX.", "X..X", "...X", "..X.", ".X..", "X...", "XXXX"});
        m.put('3', new String[]{".XX.", "X..X", "...X", ".XX.", "...X", "X..X", ".XX."});
        m.put('4', new String[]{"X..X", "X..X", "X..X", "XXXX", "...X", "...X", "...X"});
        m.put('5', new String[]{"XXXX", "X...", "X...", "XXX.", "...X", "X..X", ".XX."});
        m.put('6', new String[]{".XX.", "X..X", "X...", "XXX.", "X..X", "X..X", ".XX."});
        m.put('7', new String[]{"XXXX", "...X", "...X", "..X.", ".X..", ".X..", ".X.."});
        m.put('8', new String[]{".XX.", "X..X", "X..X", ".XX.", "X..X", "X..X", ".XX."});
        m.put('9', new String[]{".XX.", "X..X", "X..X", ".XXX", "...X", "X..X", ".XX."});
        m.put('.', new String[]{".", ".", ".", ".", ".", ".", "X"});
        m.put('%', new String[]{"XX.X", "XX.X", "..X.", ".X..", ".X..", "X.XX", "X.XX"});
        m.put('S', new String[]{".XXX", "X...", "X...", ".XX.", "...X", "...X", "XXX."});
        m.put('E', new String[]{"XXXX", "X...", "X...", "XXX.", "X...", "X...", "XXXX"});
        m.put('N', new String[]{"X..X", "XX.X", "XXXX", "X.XX", "X..X", "X..X", "X..X"});
        m.put('I', new String[]{"XXX", ".X.", ".X.", ".X.", ".X.", ".X.", "XXX"});
        m.put('G', new String[]{".XX.", "X..X", "X...", "X.XX", "X..X", "X..X", ".XX."});
        m.put('R', new String[]{"XXX.", "X..X", "X..X", "XXX.", "X.X.", "X..X", "X..X"});
        m.put('U', new String[]{"X..X", "X..X", "X..X", "X..X", "X..X", "X..X", ".XX."});
        m.put('T', new String[]{"XXXX", ".X..", ".X..", ".X..", ".X..", ".X..", ".X.."});
        return m;
    }

    private static void blendPixel(byte[] rgba, int size, int x, int y,
                                   int r, int g, int b, double alpha) {
        if (x < 0 || x >= size || y < 0 || y >= size || alpha <= 0.0) {
            return;
        }
        int idx = (y * size + x) * 4;
        double a = Math.min(1.0, Math.max(0.0, alpha));
        double inv = 1.0 - a;
        int cr = rgba[idx] & 0xff;
        int cg = rgba[idx + 1] & 0xff;
        int cb = rgba[idx + 2] & 0xff;
        rgba[idx] = (byte) Math.round(cr * inv + r * a);
        rgba[idx + 1] = (byte) Math.round(cg * inv + g * a);
        rgba[idx + 2] = (byte) Math.round(cb * inv + b * a);
        rgba[idx + 3] = (byte) 0xff;
    }

    private static void fillCircle(byte[] rgba, int size, double cx, double cy, double radius,
                                   int r, int g, int b) {
        int x0 = Math.max(0, (int) Math.floor(cx - radius - 1.5));
        int x1 = Math.min(size - 1, (int) Math.ceil(cx + radius + 1.5));
        int y0 = Math.max(0, (int) Math.floor(cy - radius - 1.5));
        int y1 = Math.min(size - 1, (int) Math.ceil(cy + radius + 1.5));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double d = Math.hypot(x - cx, y - cy);
                if (d <= radius - 0.5) {
                    blendPixel(rgba, size, x, y, r, g, b, 1.0);
                } else if (d <= radius + 0.7) {
                    double alpha = Math.max(0.0, 1.0 - (d - (radius - 0.5)) / 1.2);
                    blendPixel(rgba, size, x, y, r, g, b, alpha);
                }
            }
        }
    }

    private static void fillRotatedPoint(byte[] rgba, int size, double cx, double cy,
                                         double lx, double ly, double cos, double sin,
                                         double radius, int r, int g, int b) {
        double dx = lx - cx;
        double dy = ly - cy;
        double rx = cx + dx * cos - dy * sin;
        double ry = cy + dx * sin + dy * cos;
        fillCircle(rgba, size, rx, ry, radius, r, g, b);
    }

    private static byte[] renderAriaScene(String text, double angleDeg,
                                        boolean addGlare, boolean whiteCoreDots,
                                        int progressPills, int dotR, int dotG, int dotB) {
        int size = 480;
        byte[] rgba = new byte[size * size * 4];
        double cx = size * 0.5;
        double cy = size * 0.5;

        // Dark glass background and circular silver bezel
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double d = Math.hypot(x - cx, y - cy);
                int idx = (y * size + x) * 4;
                if (d >= 194.0 && d <= 222.0) {
                    rgba[idx] = (byte) 195;
                    rgba[idx + 1] = (byte) 198;
                    rgba[idx + 2] = (byte) 200;
                } else {
                    rgba[idx] = 18;
                    rgba[idx + 1] = 22;
                    rgba[idx + 2] = 28;
                }
                rgba[idx + 3] = (byte) 0xff;
            }
        }

        double rad = Math.toRadians(angleDeg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);

        int pitch = 16;
        double dotRadius = 6.2;
        int totalCols = 0;
        for (int i = 0; i < text.length(); i++) {
            String[] pat = FONT.get(text.charAt(i));
            assertNotNull("Missing test glyph for " + text.charAt(i), pat);
            totalCols += pat[0].length();
            if (i + 1 < text.length()) {
                totalCols += 1;
            }
        }
        double startX = cx - (totalCols * pitch) * 0.5 + pitch * 0.5;
        double startY = cy - (7 * pitch) * 0.5 + pitch * 0.5 + 14.0;

        // Optional upper progress-bar pills along an upper circular arc
        if (progressPills > 0) {
            int count = Math.min(progressPills, 16);
            double arcRadius = 152.0;
            for (int i = 0; i < count; i++) {
                double aStart = 158.0 - i * 8.5;
                for (double a = aStart; a >= aStart - 4.5; a -= 1.0) {
                    double ar = Math.toRadians(a);
                    double lx = cx + arcRadius * Math.cos(ar);
                    double ly = cy - arcRadius * Math.sin(ar);
                    fillRotatedPoint(rgba, size, cx, cy, lx, ly, cos, sin,
                            6.0, dotR, dotG, dotB);
                }
            }
        }

        // Draw dot-matrix glyphs
        int colCursor = 0;
        for (int i = 0; i < text.length(); i++) {
            String[] pat = FONT.get(text.charAt(i));
            int cols = pat[0].length();
            for (int r = 0; r < 7; r++) {
                for (int c = 0; c < cols; c++) {
                    if (pat[r].charAt(c) != 'X') {
                        continue;
                    }
                    double lx = startX + (colCursor + c) * pitch;
                    double ly = startY + r * pitch;
                    fillRotatedPoint(rgba, size, cx, cy, lx, ly, cos, sin,
                            dotRadius, dotR, dotG, dotB);
                    if (whiteCoreDots) {
                        fillRotatedPoint(rgba, size, cx, cy, lx, ly, cos, sin,
                                dotRadius * 0.45, 255, 255, 255);
                    }
                }
            }
            colCursor += cols + 1;
        }

        // Optional bright glare patch across bezel and glass
        if (addGlare) {
            double gx = 360.0;
            double gy = 275.0;
            for (int y = 215; y <= 335; y++) {
                for (int x = 280; x <= 440; x++) {
                    double nx = (x - gx) / 75.0;
                    double ny = (y - gy) / 55.0;
                    if (nx * nx + ny * ny <= 1.0) {
                        blendPixel(rgba, size, x, y, 248, 246, 238, 0.55);
                    }
                }
            }
        }

        return rgba;
    }

    @Test
    public void recognizesAllDigitsAcrossWeights() {
        AriaDotMatrixCore core = new AriaDotMatrixCore();
        String[] weights = {
                "15.4", "67.6", "80.2", "93.1", "104.5", "128.9", "230.7", "8.5", "196.0"
        };
        for (String w : weights) {
            byte[] rgba = renderAriaScene(w, 0.0, false, false, 0, 10, 110, 210);
            AriaDotMatrixCore.RecognitionResult res = core.recognizeRgba(rgba, 480, 480, 4);
            assertTrue("Should detect blue dots for " + w, res.foundBlueDots);
            assertEquals("Failed for weight " + w + " (raw=" + res.rawText + ")", w, res.text);
        }
    }

    @Test
    public void recognizesTiltedDisplays() {
        AriaDotMatrixCore core = new AriaDotMatrixCore();
        double[] angles = {-15.0, -10.0, 10.0, 15.0};
        for (double angle : angles) {
            byte[] rgba = renderAriaScene("67.6", angle, false, false, 0, 12, 115, 215);
            AriaDotMatrixCore.RecognitionResult res = core.recognizeRgba(rgba, 480, 480, 4);
            assertTrue("Should detect blue dots at angle " + angle, res.foundBlueDots);
            assertEquals("Failed at tilt " + angle + " (est=" + res.angleDeg + ")", "67.6", res.text);
        }
    }

    @Test
    public void ignoresUpperProgressArcPillsAndGlareAndWhiteCores() {
        AriaDotMatrixCore core = new AriaDotMatrixCore();

        // Single pill + glare
        byte[] singlePill = renderAriaScene("67.6", -6.0, true, false, 1, 8, 105, 200);
        AriaDotMatrixCore.RecognitionResult res1 = core.recognizeRgba(singlePill, 480, 480, 4);
        assertEquals("67.6", res1.text);

        // Full 16-pill arc + glare + white-clipped cores
        byte[] fullArc = renderAriaScene("84.9", 4.0, true, true, 16, 8, 105, 200);
        AriaDotMatrixCore.RecognitionResult res2 = core.recognizeRgba(fullArc, 480, 480, 4);
        assertEquals("84.9", res2.text);
    }

    @Test
    public void rejectsNonWeightScreensAndInvalidDisplays() {
        AriaDotMatrixCore core = new AriaDotMatrixCore();

        String[] nonWeightScreens = {"22.5%", "0.0", "SENSING", "ERR", "GUEST"};
        for (String screen : nonWeightScreens) {
            byte[] rgba = renderAriaScene(screen, 0.0, false, false, 0, 10, 110, 210);
            AriaDotMatrixCore.RecognitionResult res = core.recognizeRgba(rgba, 480, 480, 4);
            assertNull("Must reject non-weight screen " + screen + ", got " + res.text, res.text);
        }

        // Gray/white display (like 7-segment Aria Air) should not trigger blue dot mode
        byte[] grayScale = renderAriaScene("67.6", 0.0, false, false, 0, 220, 225, 225);
        AriaDotMatrixCore.RecognitionResult grayRes = core.recognizeRgba(grayScale, 480, 480, 4);
        assertFalse("Gray/white digits must not be detected as blue dots", grayRes.foundBlueDots);
        assertNull(grayRes.text);

        // Solid blue background should not trigger false detection
        int size = 480;
        byte[] solidBlue = new byte[size * size * 4];
        for (int i = 0; i < size * size; i++) {
            solidBlue[i * 4] = 10;
            solidBlue[i * 4 + 1] = 90;
            solidBlue[i * 4 + 2] = (byte) 220;
            solidBlue[i * 4 + 3] = (byte) 0xff;
        }
        AriaDotMatrixCore.RecognitionResult solidRes = core.recognizeRgba(solidBlue, size, size, 4);
        assertFalse("Solid blue frame should not pass blue area bounds", solidRes.foundBlueDots);
        assertNull(solidRes.text);
    }

    @Test
    public void supportsRgbThreeChannelInput() {
        AriaDotMatrixCore core = new AriaDotMatrixCore();
        byte[] rgba = renderAriaScene("15.4", 0.0, false, false, 0, 10, 110, 210);
        int pixels = 480 * 480;
        byte[] rgb = new byte[pixels * 3];
        for (int i = 0; i < pixels; i++) {
            rgb[i * 3] = rgba[i * 4];
            rgb[i * 3 + 1] = rgba[i * 4 + 1];
            rgb[i * 3 + 2] = rgba[i * 4 + 2];
        }
        AriaDotMatrixCore.RecognitionResult res = core.recognizeRgba(rgb, 480, 480, 3);
        assertEquals("15.4", res.text);
    }

    @Test
    public void validatesWeightStringsAndDisplayModePreferences() {
        assertTrue(AriaDotMatrixCore.isValidWeightString("15.4"));
        assertTrue(AriaDotMatrixCore.isValidWeightString("128.9"));
        assertTrue(AriaDotMatrixCore.isValidWeightString("8.5"));
        assertFalse(AriaDotMatrixCore.isValidWeightString("0.0"));
        assertFalse(AriaDotMatrixCore.isValidWeightString("0.5"));
        assertFalse(AriaDotMatrixCore.isValidWeightString("500.1"));
        assertFalse(AriaDotMatrixCore.isValidWeightString("154"));
        assertFalse(AriaDotMatrixCore.isValidWeightString("22.5%"));

        assertEquals(Digitizer.DisplayMode.AUTO, Digitizer.DisplayMode.fromString("auto"));
        assertEquals(Digitizer.DisplayMode.AUTO, Digitizer.DisplayMode.fromString(null));
        assertEquals(Digitizer.DisplayMode.AUTO, Digitizer.DisplayMode.fromString("unknown"));
        assertEquals(Digitizer.DisplayMode.FITBIT_ARIA, Digitizer.DisplayMode.fromString("aria"));
        assertEquals(Digitizer.DisplayMode.SEVEN_SEGMENT, Digitizer.DisplayMode.fromString("7seg"));
    }
}
