package com.drinkcat.smarterscale;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java dot-matrix digit recognizer tailored for Fitbit Aria blue LED/LCD displays.
 *
 * <p>Operates on an RGBA or RGB byte buffer without Android or OpenCV JNI dependencies so it can
 * also run directly in host JVM unit tests.
 */
public class AriaDotMatrixCore {

    public static final class DetectedGlyph {
        public final int x1;
        public final int y1;
        public final int x2;
        public final int y2;
        public final String symbol;
        public final double confidence;
        public final double margin;

        public DetectedGlyph(int x1, int y1, int x2, int y2, String symbol,
                             double confidence, double margin) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.symbol = symbol;
            this.confidence = confidence;
            this.margin = margin;
        }
    }

    public static final class RecognitionResult {
        public final String text;
        public final String rawText;
        public final double angleDeg;
        public final int bandY1;
        public final int bandY2;
        public final List<DetectedGlyph> glyphs;
        public final boolean foundBlueDots;
        public final int roiWidth;
        public final int roiHeight;

        public RecognitionResult(String text, String rawText, double angleDeg,
                                 int bandY1, int bandY2, List<DetectedGlyph> glyphs,
                                 boolean foundBlueDots, int roiWidth, int roiHeight) {
            this.text = text;
            this.rawText = rawText;
            this.angleDeg = angleDeg;
            this.bandY1 = bandY1;
            this.bandY2 = bandY2;
            this.glyphs = Collections.unmodifiableList(glyphs);
            this.foundBlueDots = foundBlueDots;
            this.roiWidth = roiWidth;
            this.roiHeight = roiHeight;
        }

        public static RecognitionResult empty(int width, int height, boolean foundBlueDots) {
            return new RecognitionResult(
                    null, "", 0.0, -1, -1, Collections.emptyList(), foundBlueDots, width, height);
        }
    }

    private static final class TemplateEntry {
        final String digit;
        final double[] patch;
        final boolean barOnly;

        TemplateEntry(String digit, double[] patch, boolean barOnly) {
            this.digit = digit;
            this.patch = patch;
            this.barOnly = barOnly;
        }
    }

    private static final class Band {
        final int y1;
        final int y2;
        final int totalPixels;

        Band(int y1, int y2, int totalPixels) {
            this.y1 = y1;
            this.y2 = y2;
            this.totalPixels = totalPixels;
        }
    }

    private enum SegmentKind {
        DOT,
        UPPER_ICON,
        DIGIT,
        INVALID
    }

    private static final int PATCH_W = 16;
    private static final int PATCH_H = 28;
    private static final int MIN_BLUE_SCORE = 55;
    private static final double ADAPTIVE_BLUE_FRACTION = 0.42;
    private static final double MIN_ZNCC_CONFIDENCE = 0.62;
    private static final double MIN_ZNCC_MARGIN = 0.06;

    private static final List<TemplateEntry> TEMPLATES = buildTemplates();

    private static List<TemplateEntry> buildTemplates() {
        Map<String, List<String[]>> patterns = new LinkedHashMap<>();
        patterns.put("0", Arrays.asList(
                new String[]{".XX.", "X..X", "X..X", "X..X", "X..X", "X..X", ".XX."},
                new String[]{".XX.", "X..X", "X.XX", "XX.X", "X..X", "X..X", ".XX."},
                new String[]{"XXXX", "X..X", "X..X", "X..X", "X..X", "X..X", "XXXX"}
        ));
        patterns.put("1", Arrays.asList(
                new String[]{".X.", "XX.", ".X.", ".X.", ".X.", ".X.", "XXX"},
                new String[]{".X.", "XX.", ".X.", ".X.", ".X.", ".X.", ".X."},
                new String[]{".X", "XX", ".X", ".X", ".X", ".X", ".X"},
                new String[]{"X", "X", "X", "X", "X", "X", "X"}
        ));
        patterns.put("2", Arrays.asList(
                new String[]{".XX.", "X..X", "...X", "..X.", ".X..", "X...", "XXXX"},
                new String[]{".XX.", "X..X", "...X", ".XX.", "X...", "X...", "XXXX"},
                new String[]{".XX.", "X..X", "...X", "..X.", "X...", "X...", "XXXX"},
                new String[]{"XXX.", "...X", "...X", ".XX.", "X...", "X...", "XXXX"}
        ));
        patterns.put("3", Arrays.asList(
                new String[]{".XX.", "X..X", "...X", "..X.", "...X", "X..X", ".XX."},
                new String[]{".XX.", "X..X", "...X", ".XX.", "...X", "X..X", ".XX."},
                new String[]{"XXXX", "...X", "..X.", ".XX.", "...X", "X..X", ".XX."}
        ));
        patterns.put("4", Arrays.asList(
                new String[]{"X..X", "X..X", "X..X", "XXXX", "...X", "...X", "...X"},
                new String[]{"..X.", ".XX.", "X.X.", "XXXX", "..X.", "..X.", "..X."}
        ));
        patterns.put("5", Arrays.asList(
                new String[]{"XXXX", "X...", "X...", "XXX.", "...X", "X..X", ".XX."},
                new String[]{"XXXX", "X...", "X...", "XXXX", "...X", "X..X", ".XX."}
        ));
        patterns.put("6", Arrays.asList(
                new String[]{".XX.", "X..X", "X...", "XXX.", "X..X", "X..X", ".XX."},
                new String[]{".XX.", "X...", "X...", "XXX.", "X..X", "X..X", ".XX."},
                new String[]{"..XX", ".X..", "X...", "XXX.", "X..X", "X..X", ".XX."}
        ));
        patterns.put("7", Arrays.asList(
                new String[]{"XXXX", "...X", "...X", "..X.", ".X..", ".X..", ".X.."},
                new String[]{"XXXX", "...X", "..X.", "..X.", ".X..", ".X..", ".X.."},
                new String[]{"XXXX", "...X", "...X", "...X", "...X", "...X", "...X"}
        ));
        patterns.put("8", Arrays.asList(
                new String[]{".XX.", "X..X", "X..X", ".XX.", "X..X", "X..X", ".XX."},
                new String[]{"XXXX", "X..X", "X..X", ".XX.", "X..X", "X..X", "XXXX"}
        ));
        patterns.put("9", Arrays.asList(
                new String[]{".XX.", "X..X", "X..X", ".XXX", "...X", "X..X", ".XX."},
                new String[]{".XX.", "X..X", "X..X", ".XXX", "...X", "...X", ".XX."},
                new String[]{".XX.", "X..X", "X..X", ".XXX", "...X", "..X.", ".XX."}
        ));

        List<TemplateEntry> list = new ArrayList<>();
        for (Map.Entry<String, List<String[]>> entry : patterns.entrySet()) {
            String digit = entry.getKey();
            for (String[] pat : entry.getValue()) {
                boolean barOnly = pat[0].length() == 1;
                list.add(new TemplateEntry(digit, renderTemplate(pat, PATCH_W, PATCH_H), barOnly));
            }
        }
        return Collections.unmodifiableList(list);
    }

    private static double[] renderTemplate(String[] rows, int tw, int th) {
        int nr = rows.length;
        int nc = rows[0].length();
        double[] img = new double[tw * th];
        double cellW = (double) tw / nc;
        double cellH = (double) th / nr;
        double radX = cellW * 0.36;
        double radY = cellH * 0.36;
        for (int r = 0; r < nr; r++) {
            for (int c = 0; c < nc; c++) {
                if (rows[r].charAt(c) != 'X') {
                    continue;
                }
                double cx = (c + 0.5) * cellW;
                double cy = (r + 0.5) * cellH;
                for (int y = 0; y < th; y++) {
                    for (int x = 0; x < tw; x++) {
                        double dx = (x + 0.5 - cx) / radX;
                        double dy = (y + 0.5 - cy) / radY;
                        double v = Math.exp(-0.5 * (dx * dx + dy * dy));
                        int idx = y * tw + x;
                        if (v > img[idx]) {
                            img[idx] = v;
                        }
                    }
                }
            }
        }
        return img;
    }

    /**
     * Recognizes a Fitbit Aria weight readout from an RGBA or RGB ROI buffer.
     *
     * @param pixels   byte buffer in row-major order where byte 0=R, 1=G, 2=B (and 3=A if 4 channels)
     * @param width    image width in pixels
     * @param height   image height in pixels
     * @param channels 3 (RGB) or 4 (RGBA)
     */
    public RecognitionResult recognizeRgba(byte[] pixels, int width, int height, int channels) {
        if (pixels == null || width <= 0 || height <= 0 || (channels != 3 && channels != 4)) {
            return RecognitionResult.empty(Math.max(0, width), Math.max(0, height), false);
        }
        int totalPixels = width * height;
        if (pixels.length < totalPixels * channels) {
            return RecognitionResult.empty(width, height, false);
        }

        // 1. Blue-excess extraction and saturated-white core detection
        int[] bScore = new int[totalPixels];
        boolean[] satWhite = new boolean[totalPixels];
        int maxB = 0;
        for (int i = 0, p = 0; i < totalPixels; i++, p += channels) {
            int r = pixels[p] & 0xff;
            int g = pixels[p + 1] & 0xff;
            int b = pixels[p + 2] & 0xff;
            int score = (b >= 80 && b > r) ? (b - r) : 0;
            bScore[i] = score;
            if (score > maxB) {
                maxB = score;
            }
            if (b >= 230 && g >= 210 && r >= 180) {
                satWhite[i] = true;
            }
        }

        if (maxB < MIN_BLUE_SCORE) {
            return RecognitionResult.empty(width, height, false);
        }

        int thr = Math.max(MIN_BLUE_SCORE, (int) Math.round(maxB * ADAPTIVE_BLUE_FRACTION));
        boolean[] blueMask = new boolean[totalPixels];
        int blueCount = 0;
        for (int i = 0; i < totalPixels; i++) {
            if (bScore[i] >= thr) {
                blueMask[i] = true;
                blueCount++;
            }
        }

        int minBluePixels = Math.max(30, totalPixels / 1500);
        int maxBluePixels = (int) (totalPixels * 0.35);
        if (blueCount < minBluePixels || blueCount > maxBluePixels) {
            return RecognitionResult.empty(width, height, false);
        }

        // 2. Overexposed white-core recovery for LED cores clipped to white
        int rCore = Math.max(4, (int) Math.round(Math.min(width, height) * 0.025));
        boolean[] rawMask = Arrays.copyOf(blueMask, totalPixels);
        for (int y = 0; y < height; y++) {
            int rowOff = y * width;
            for (int x = 0; x < width; x++) {
                int idx = rowOff + x;
                if (rawMask[idx] || !satWhite[idx]) {
                    continue;
                }
                int dirs = 0;
                for (int d = 1; d <= rCore && x - d >= 0; d++) {
                    if (blueMask[rowOff + (x - d)]) {
                        dirs++;
                        break;
                    }
                }
                for (int d = 1; d <= rCore && x + d < width; d++) {
                    if (blueMask[rowOff + (x + d)]) {
                        dirs++;
                        break;
                    }
                }
                for (int d = 1; d <= rCore && y - d >= 0; d++) {
                    if (blueMask[(y - d) * width + x]) {
                        dirs++;
                        break;
                    }
                }
                for (int d = 1; d <= rCore && y + d < height; d++) {
                    if (blueMask[(y + d) * width + x]) {
                        dirs++;
                        break;
                    }
                }
                if (dirs >= 3) {
                    rawMask[idx] = true;
                }
            }
        }

        // 3. Aliasing-free projection-energy deskew
        double angle = estimateAngleDeg(rawMask, width, height);
        boolean[] mask = rawMask;
        if (Math.abs(angle) > 0.5) {
            mask = rotateMask(rawMask, width, height, angle);
        }

        // 4. Multi-band horizontal segmentation
        int[] rowSum = new int[height];
        for (int y = 0; y < height; y++) {
            int rowOff = y * width;
            int cnt = 0;
            for (int x = 0; x < width; x++) {
                if (mask[rowOff + x]) {
                    cnt++;
                }
            }
            rowSum[y] = cnt;
        }

        int rowThresh = Math.max(1, width / 200);
        int maxRowGap = Math.max(4, (int) (Math.min(width, height) * 0.020));
        List<Band> bands = findHorizontalBands(rowSum, height, rowThresh, maxRowGap);

        int minBandH = Math.max(20, (int) (height * 0.06));
        int maxBandH = (int) (height * 0.65);

        RecognitionResult bestPartial = null;
        for (Band band : bands) {
            int bh = band.y2 - band.y1 + 1;
            if (bh < minBandH || bh > maxBandH) {
                continue;
            }
            RecognitionResult candidate = recognizeBand(mask, width, height, band, angle);
            if (candidate.text != null) {
                return candidate;
            }
            if (bestPartial == null && !candidate.glyphs.isEmpty()) {
                bestPartial = candidate;
            }
        }

        if (bestPartial != null) {
            return bestPartial;
        }
        int fallbackY1 = bands.isEmpty() ? -1 : bands.get(0).y1;
        int fallbackY2 = bands.isEmpty() ? -1 : bands.get(0).y2;
        return new RecognitionResult(
                null, "", angle, fallbackY1, fallbackY2, Collections.emptyList(), true, width, height);
    }

    private static double estimateAngleDeg(boolean[] mask, int width, int height) {
        int step = Math.max(1, Math.min(width, height) / 180);
        double binSize = Math.max(2.0, step * 1.5);
        List<int[]> pts = new ArrayList<>();
        double sx = 0.0;
        double sy = 0.0;
        for (int y = 0; y < height; y += step) {
            int rowOff = y * width;
            for (int x = 0; x < width; x += step) {
                if (mask[rowOff + x]) {
                    pts.add(new int[]{x, y});
                    sx += x;
                    sy += y;
                }
            }
        }
        if (pts.size() < 20) {
            return 0.0;
        }
        double cx = sx / pts.size();
        double cy = sy / pts.size();
        int span = (int) Math.ceil(Math.hypot(width, height));
        int bins = (int) (span * 2.0 / binSize) + 8;
        int offset = bins / 2;
        double[] hist = new double[bins];

        double bestAngle = 0.0;
        double bestScore = -1.0;

        for (int pass = 0; pass < 2; pass++) {
            double start = (pass == 0) ? -25.0 : bestAngle - 2.0;
            double end = (pass == 0) ? 25.0 : bestAngle + 2.0;
            double inc = (pass == 0) ? 2.0 : 0.5;
            for (double deg = start; deg <= end + 1e-6; deg += inc) {
                double rad = Math.toRadians(-deg);
                double sin = Math.sin(rad);
                double cos = Math.cos(rad);
                Arrays.fill(hist, 0.0);
                for (int[] p : pts) {
                    double yr = ((p[0] - cx) * sin + (p[1] - cy) * cos) / binSize + offset;
                    int b0 = (int) Math.floor(yr);
                    double frac = yr - b0;
                    if (b0 >= 0 && b0 + 1 < bins) {
                        hist[b0] += 1.0 - frac;
                        hist[b0 + 1] += frac;
                    }
                }
                double energy = 0.0;
                for (double v : hist) {
                    energy += v * v;
                }
                if (energy > bestScore) {
                    bestScore = energy;
                    bestAngle = deg;
                }
            }
        }
        return bestAngle;
    }

    private static boolean[] rotateMask(boolean[] src, int width, int height, double angleDeg) {
        boolean[] dst = new boolean[width * height];
        double rad = Math.toRadians(angleDeg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double cx = width * 0.5;
        double cy = height * 0.5;
        for (int y = 0; y < height; y++) {
            double dy = y - cy;
            int rowOff = y * width;
            for (int x = 0; x < width; x++) {
                double dx = x - cx;
                int sx = (int) Math.round(cx + dx * cos - dy * sin);
                int sy = (int) Math.round(cy + dx * sin + dy * cos);
                if (sx >= 0 && sx < width && sy >= 0 && sy < height) {
                    dst[rowOff + x] = src[sy * width + sx];
                }
            }
        }
        return dst;
    }

    private static List<Band> findHorizontalBands(int[] rowSum, int height, int rowThresh, int maxGap) {
        List<Band> bands = new ArrayList<>();
        int curStart = -1;
        int lastActive = -1;
        int curTotal = 0;
        for (int y = 0; y < height; y++) {
            if (rowSum[y] > rowThresh) {
                if (curStart < 0) {
                    curStart = y;
                    curTotal = 0;
                }
                curTotal += rowSum[y];
                lastActive = y;
            } else if (curStart >= 0 && (y - lastActive) > maxGap) {
                bands.add(new Band(curStart, lastActive, curTotal));
                curStart = -1;
                lastActive = -1;
                curTotal = 0;
            }
        }
        if (curStart >= 0) {
            bands.add(new Band(curStart, lastActive, curTotal));
        }
        bands.sort((a, b) -> Integer.compare(b.totalPixels, a.totalPixels));
        return bands;
    }

    private static RecognitionResult recognizeBand(boolean[] mask, int width, int height,
                                                   Band band, double angleDeg) {
        int bandY1 = band.y1;
        int bandY2 = band.y2;
        int bandH = bandY2 - bandY1 + 1;

        int[] colSum = new int[width];
        for (int y = bandY1; y <= bandY2; y++) {
            int rowOff = y * width;
            for (int x = 0; x < width; x++) {
                if (mask[rowOff + x]) {
                    colSum[x]++;
                }
            }
        }

        int valleyThr = Math.max(0, (int) (bandH * 0.03));
        int minSegW = Math.max(2, (int) (bandH * 0.06));
        int maxIntraCharGap = Math.max(2, (int) Math.round(bandH * 0.055));
        List<int[]> rawRuns = new ArrayList<>();
        int sx = -1;
        for (int x = 0; x < width; x++) {
            if (colSum[x] > valleyThr) {
                if (sx < 0) {
                    sx = x;
                }
            } else if (sx >= 0) {
                rawRuns.add(new int[]{sx, x - 1});
                sx = -1;
            }
        }
        if (sx >= 0) {
            rawRuns.add(new int[]{sx, width - 1});
        }

        // Merge tiny intra-digit dot gaps (when dots are sharp/unbloomed) before filtering widths
        List<int[]> mergedSegs = new ArrayList<>();
        for (int[] run : rawRuns) {
            if (!mergedSegs.isEmpty()) {
                int[] prev = mergedSegs.get(mergedSegs.size() - 1);
                int gap = run[0] - prev[1] - 1;
                int mergedW = run[1] - prev[0] + 1;
                if (gap <= maxIntraCharGap && mergedW <= bandH * 0.85) {
                    prev[1] = run[1];
                    continue;
                }
            }
            mergedSegs.add(new int[]{run[0], run[1]});
        }

        // Filter tiny noise slivers and split overly wide segments merged by LED bloom
        List<int[]> segs = new ArrayList<>();
        for (int[] seg : mergedSegs) {
            if (seg[1] - seg[0] + 1 >= minSegW) {
                splitWideSegment(colSum, valleyThr, minSegW, bandH, seg[0], seg[1], 0, segs);
            }
        }

        if (segs.isEmpty()) {
            return new RecognitionResult(
                    null, "", angleDeg, bandY1, bandY2, Collections.emptyList(), true, width, height);
        }

        // Classify segment kinds and locate outer full-height bounds to ignore outer stray icons
        int n = segs.size();
        int[] segCy1 = new int[n];
        int[] segCy2 = new int[n];
        SegmentKind[] kinds = new SegmentKind[n];
        int firstFullIdx = -1;
        int lastFullIdx = -1;

        for (int i = 0; i < n; i++) {
            int x1 = segs.get(i)[0];
            int x2 = segs.get(i)[1];
            int sw = x2 - x1 + 1;
            int cy1 = bandY2;
            int cy2 = bandY1;
            for (int y = bandY1; y <= bandY2; y++) {
                int rowOff = y * width;
                for (int x = x1; x <= x2; x++) {
                    if (mask[rowOff + x]) {
                        if (y < cy1) cy1 = y;
                        if (y > cy2) cy2 = y;
                    }
                }
            }
            segCy1[i] = cy1;
            segCy2[i] = cy2;
            kinds[i] = classifySegment(sw, cy1, cy2, bandY1, bandH);
            if (kinds[i] == SegmentKind.DIGIT) {
                if (firstFullIdx < 0) firstFullIdx = i;
                lastFullIdx = i;
            }
        }

        if (firstFullIdx < 0) {
            return new RecognitionResult(
                    null, "", angleDeg, bandY1, bandY2, Collections.emptyList(), true, width, height);
        }

        // Recompute tight bandY1/bandY2 excluding outer stray upper icons so digit heights normalize cleanly
        int tightY1 = bandY2;
        int tightY2 = bandY1;
        boolean hasOuterUpperIcon = false;
        for (int i = 0; i < n; i++) {
            if (kinds[i] == SegmentKind.UPPER_ICON && (i < firstFullIdx || i > lastFullIdx)) {
                hasOuterUpperIcon = true;
                continue;
            }
            if (segCy1[i] < tightY1) tightY1 = segCy1[i];
            if (segCy2[i] > tightY2) tightY2 = segCy2[i];
        }
        if (hasOuterUpperIcon && tightY2 >= tightY1 && (tightY2 - tightY1 + 1) >= 16) {
            bandY1 = tightY1;
            bandY2 = tightY2;
            bandH = bandY2 - bandY1 + 1;
            firstFullIdx = -1;
            lastFullIdx = -1;
            for (int i = 0; i < n; i++) {
                if (kinds[i] == SegmentKind.UPPER_ICON) {
                    continue;
                }
                int sw = segs.get(i)[1] - segs.get(i)[0] + 1;
                kinds[i] = classifySegment(sw, segCy1[i], segCy2[i], bandY1, bandH);
                if (kinds[i] == SegmentKind.DIGIT) {
                    if (firstFullIdx < 0) firstFullIdx = i;
                    lastFullIdx = i;
                }
            }
            if (firstFullIdx < 0) {
                return new RecognitionResult(
                        null, "", angleDeg, bandY1, bandY2, Collections.emptyList(), true, width, height);
            }
        }

        List<DetectedGlyph> glyphs = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean bandValid = true;

        for (int i = 0; i < n; i++) {
            if (kinds[i] == SegmentKind.UPPER_ICON) {
                if (i < firstFullIdx || i > lastFullIdx) {
                    continue;
                }
                bandValid = false;
                break;
            }
            if (kinds[i] == SegmentKind.INVALID) {
                bandValid = false;
                break;
            }

            int x1 = segs.get(i)[0];
            int x2 = segs.get(i)[1];
            int sw = x2 - x1 + 1;

            if (kinds[i] == SegmentKind.DOT) {
                glyphs.add(new DetectedGlyph(x1, segCy1[i], x2, segCy2[i], ".", 1.0, 1.0));
                sb.append('.');
                continue;
            }

            double relW = (double) sw / bandH;
            double[] patch = extractPatch(mask, width, x1, x2, bandY1, bandY2);
            patch = blur3x3(patch, PATCH_W, PATCH_H);

            double best1 = -1.0;
            double best2 = -1.0;
            String d1 = null;

            for (int d = 0; d <= 9; d++) {
                String dig = Integer.toString(d);
                if (d == 1 && relW > 0.52) {
                    continue;
                }
                if (d != 1 && (relW < 0.34 || relW > 0.78)) {
                    continue;
                }
                double bestForDigit = -1.0;
                for (TemplateEntry tmpl : TEMPLATES) {
                    if (!tmpl.digit.equals(dig)) {
                        continue;
                    }
                    if (tmpl.barOnly && relW >= 0.24) {
                        continue;
                    }
                    double s = zncc(patch, tmpl.patch);
                    if (s > bestForDigit) {
                        bestForDigit = s;
                    }
                }
                if (bestForDigit > best1) {
                    best2 = best1;
                    best1 = bestForDigit;
                    d1 = dig;
                } else if (bestForDigit > best2) {
                    best2 = bestForDigit;
                }
            }

            double margin = (best2 > -0.5) ? (best1 - best2) : best1;
            if (d1 == null || best1 < MIN_ZNCC_CONFIDENCE || margin < MIN_ZNCC_MARGIN) {
                bandValid = false;
                break;
            }

            glyphs.add(new DetectedGlyph(x1, segCy1[i], x2, segCy2[i], d1, best1, margin));
            sb.append(d1);
        }

        String rawText = sb.toString();
        String validated = null;
        if (bandValid && isValidWeightString(rawText)) {
            validated = rawText;
        }
        return new RecognitionResult(
                validated, rawText, angleDeg, bandY1, bandY2, glyphs, true, width, height);
    }

    private static SegmentKind classifySegment(int sw, int cy1, int cy2, int bandY1, int bandH) {
        int ch = cy2 - cy1 + 1;
        double relH = (double) ch / bandH;
        double relW = (double) sw / bandH;
        double relCy = ((cy1 + cy2) * 0.5 - bandY1) / bandH;
        if (relH < 0.35 && relW < 0.35 && relCy > 0.68) {
            return SegmentKind.DOT;
        }
        if (relH < 0.35 && relW < 0.42 && relCy < 0.45) {
            return SegmentKind.UPPER_ICON;
        }
        if (relH >= 0.72) {
            return SegmentKind.DIGIT;
        }
        return SegmentKind.INVALID;
    }

    private static void splitWideSegment(int[] colSum, int valleyThr, int minSegW, int bandH,
                                         int x1, int x2, int depth, List<int[]> out) {
        int sw = x2 - x1 + 1;
        if (depth < 3 && sw > bandH * 0.78) {
            int searchStart = x1 + sw / 4;
            int searchEnd = x2 - sw / 4;
            int minX = -1;
            int minVal = Integer.MAX_VALUE;
            for (int x = searchStart; x <= searchEnd; x++) {
                if (colSum[x] < minVal) {
                    minVal = colSum[x];
                    minX = x;
                }
            }
            if (minX > x1 && minX < x2 && minVal <= bandH * 0.25) {
                int lx2 = minX - 1;
                while (lx2 >= x1 && colSum[lx2] <= valleyThr) lx2--;
                int rx1 = minX + 1;
                while (rx1 <= x2 && colSum[rx1] <= valleyThr) rx1++;
                if (lx2 - x1 + 1 >= minSegW) {
                    splitWideSegment(colSum, valleyThr, minSegW, bandH, x1, lx2, depth + 1, out);
                }
                if (x2 - rx1 + 1 >= minSegW) {
                    splitWideSegment(colSum, valleyThr, minSegW, bandH, rx1, x2, depth + 1, out);
                }
                return;
            }
        }
        out.add(new int[]{x1, x2});
    }

    private static double[] extractPatch(boolean[] mask, int width,
                                         int x1, int x2, int bandY1, int bandY2) {
        int sw = x2 - x1 + 1;
        int bandH = bandY2 - bandY1 + 1;
        double[] patch = new double[PATCH_W * PATCH_H];
        for (int py = 0; py < PATCH_H; py++) {
            double sy0 = bandY1 + (double) py * bandH / PATCH_H;
            double sy1 = bandY1 + (double) (py + 1) * bandH / PATCH_H;
            int iy0 = Math.max(bandY1, (int) Math.floor(sy0));
            int iy1 = Math.min(bandY2 + 1, (int) Math.ceil(sy1));
            for (int px = 0; px < PATCH_W; px++) {
                double sx0 = x1 + (double) px * sw / PATCH_W;
                double sx1 = x1 + (double) (px + 1) * sw / PATCH_W;
                int ix0 = Math.max(x1, (int) Math.floor(sx0));
                int ix1 = Math.min(x2 + 1, (int) Math.ceil(sx1));
                double sum = 0.0;
                int cnt = 0;
                for (int y = iy0; y < iy1; y++) {
                    int rowOff = y * width;
                    for (int x = ix0; x < ix1; x++) {
                        if (mask[rowOff + x]) {
                            sum += 1.0;
                        }
                        cnt++;
                    }
                }
                patch[py * PATCH_W + px] = (cnt > 0) ? (sum / cnt) : 0.0;
            }
        }
        return patch;
    }

    private static double[] blur3x3(double[] src, int w, int h) {
        double[] dst = new double[w * h];
        final double[] k = {1, 2, 1, 2, 4, 2, 1, 2, 1};
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double s = 0.0;
                double ws = 0.0;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx;
                        if (xx < 0 || xx >= w) continue;
                        double wv = k[(dy + 1) * 3 + (dx + 1)];
                        s += src[yy * w + xx] * wv;
                        ws += wv;
                    }
                }
                dst[y * w + x] = (ws > 0.0) ? (s / ws) : 0.0;
            }
        }
        return dst;
    }

    private static double zncc(double[] a, double[] b) {
        int n = a.length;
        double ma = 0.0;
        double mb = 0.0;
        for (int i = 0; i < n; i++) {
            ma += a[i];
            mb += b[i];
        }
        ma /= n;
        mb /= n;
        double num = 0.0;
        double da = 0.0;
        double db = 0.0;
        for (int i = 0; i < n; i++) {
            double va = a[i] - ma;
            double vb = b[i] - mb;
            num += va * vb;
            da += va * va;
            db += vb * vb;
        }
        if (da < 1e-9 || db < 1e-9) {
            return 0.0;
        }
        return num / Math.sqrt(da * db);
    }

    static boolean isValidWeightString(String s) {
        if (s == null || !s.matches("^\\d{1,3}\\.\\d$")) {
            return false;
        }
        try {
            double v = Double.parseDouble(s);
            return v >= 1.0 && v <= 500.0;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
