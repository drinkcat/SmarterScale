package com.drinkcat.smarterscale;

import android.util.Log;

import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;

public class Digitizer {
    private static final String TAG = "Digitizer";

    public enum DisplayMode {
        AUTO,
        FITBIT_ARIA,
        SEVEN_SEGMENT;

        public String toPrefString() {
            switch (this) {
                case FITBIT_ARIA:
                    return "aria";
                case SEVEN_SEGMENT:
                    return "7seg";
                case AUTO:
                default:
                    return "auto";
            }
        }

        public static DisplayMode fromString(String s) {
            if ("aria".equals(s)) {
                return FITBIT_ARIA;
            }
            if ("7seg".equals(s)) {
                return SEVEN_SEGMENT;
            }
            return AUTO;
        }
    }

    private HashMap<Integer, String> DIGITMAP;

    /* TODO: This would be better as a circular buffer. */
    private LinkedList<String> mParsedText;

    /* Enable printing of logs. Only do this for debug builds as this has privacy implications. */
    private boolean mExtraLogs = false;

    private DisplayMode mDisplayMode = DisplayMode.AUTO;
    private final AriaDotMatrixCore mAriaRecognizer = new AriaDotMatrixCore();
    private byte[] mRgbaBuffer = null;

    public Digitizer(boolean extraLogs) {
        mExtraLogs = extraLogs;

        initDigitMap();

        /* TODO: setup configurable parameters? */
        mParsedText = new LinkedList<>();
    }

    public void setDisplayMode(DisplayMode mode) {
        DisplayMode next = (mode != null) ? mode : DisplayMode.AUTO;
        if (mDisplayMode != next) {
            mDisplayMode = next;
            reset();
        }
    }

    public DisplayMode getDisplayMode() {
        return mDisplayMode;
    }

    public void reset() {
        mParsedText.clear();
    }

    private void recordParsedText(String s) {
        String value = (s != null) ? s : "";
        while (mParsedText.size() >= PARSED_TEXT_ARRAY_SIZE) {
            mParsedText.removeLast();
        }
        mParsedText.addFirst(value);
    }

    public String getParsedText() {
        HashMap<String, Integer> pcount = new HashMap<String, Integer>();
        for (String p : mParsedText) {
            if (p.isEmpty())
                continue;
            int cnt = pcount.getOrDefault(p, 0) + 1;
            int threshold = p.contains(".") ? ARIA_PARSED_TEXT_ARRAY_GOOD : PARSED_TEXT_ARRAY_GOOD;
            if (cnt > threshold)
                return p;
            pcount.put(p, cnt);
        }
        return null;
    }

    /* Backward-compatible entry point for grayscale-only callers. */
    public void parseFrame(Mat input, Mat output, boolean debug) {
        parseFrame(null, input, output, debug);
    }

    /* Parse frame. Caller retains ownership of inputRgba and inputGray. */
    public void parseFrame(Mat inputRgba, Mat inputGray, Mat output, boolean debug) {
        if (mDisplayMode == DisplayMode.FITBIT_ARIA
                || (mDisplayMode == DisplayMode.AUTO && inputRgba != null && !inputRgba.empty())) {
            boolean handled = tryParseAria(inputRgba, output, debug);
            if (handled || mDisplayMode == DisplayMode.FITBIT_ARIA) {
                return;
            }
        }

        if (inputGray != null && !inputGray.empty()) {
            parseSevenSegment(inputGray, output, debug);
        }
    }

    private boolean tryParseAria(Mat inputRgba, Mat output, boolean debug) {
        if (inputRgba == null || inputRgba.empty()) {
            if (mDisplayMode == DisplayMode.FITBIT_ARIA) {
                recordParsedText("");
                if (output != null && !output.empty()) {
                    Size outSize = output.size();
                    int roiSize = Math.max(1, (int) (Math.min(outSize.width, outSize.height) * ARIA_ROI_SIZE));
                    Rect ariaCrop = new Rect(
                            (int) (outSize.width - roiSize) / 2,
                            (int) (outSize.height - roiSize) / 2,
                            roiSize, roiSize);
                    Imgproc.rectangle(output, ariaCrop, new Scalar(255, 0, 0),
                            Math.max(2, (int) (0.005 * outSize.width)));
                }
            }
            return false;
        }

        Size inputSize = inputRgba.size();
        int roiSize = Math.max(1, (int) (Math.min(inputSize.width, inputSize.height) * ARIA_ROI_SIZE));
        Rect ariaCrop = new Rect(
                (int) (inputSize.width - roiSize) / 2,
                (int) (inputSize.height - roiSize) / 2,
                roiSize, roiSize);

        Mat rgbaCrop = null;
        Mat workMat = null;
        Mat outputCrop = null;
        try {
            rgbaCrop = inputRgba.submat(ariaCrop);
            if (roiSize > ARIA_MAX_ROI_DIM) {
                workMat = new Mat();
                Imgproc.resize(rgbaCrop, workMat, new Size(ARIA_MAX_ROI_DIM, ARIA_MAX_ROI_DIM),
                        0, 0, Imgproc.INTER_AREA);
            } else {
                workMat = rgbaCrop.clone();
            }

            int channels = workMat.channels();
            int needed = workMat.cols() * workMat.rows() * channels;
            if (mRgbaBuffer == null || mRgbaBuffer.length != needed) {
                mRgbaBuffer = new byte[needed];
            }
            workMat.get(0, 0, mRgbaBuffer);

            AriaDotMatrixCore.RecognitionResult result = mAriaRecognizer.recognizeRgba(
                    mRgbaBuffer, workMat.cols(), workMat.rows(), channels);

            if (mDisplayMode != DisplayMode.FITBIT_ARIA && !result.foundBlueDots) {
                return false;
            }

            recordParsedText(result.text);
            if (mExtraLogs) {
                Log.d(TAG, String.format(Locale.US,
                        "Aria: text=%s raw=%s angle=%.1f blue=%s",
                        result.text, result.rawText, result.angleDeg, result.foundBlueDots));
            }

            if (output != null && !output.empty()) {
                Imgproc.rectangle(output, ariaCrop, new Scalar(255, 0, 0),
                        Math.max(2, (int) (0.005 * inputSize.width)));

                if (debug) {
                    outputCrop = output.submat(ariaCrop);
                    drawAriaDebugOverlay(outputCrop, result, workMat.cols(), workMat.rows());
                }
            }
            return true;
        } finally {
            if (outputCrop != null) outputCrop.release();
            if (workMat != null) workMat.release();
            if (rgbaCrop != null) rgbaCrop.release();
        }
    }

    private void drawAriaDebugOverlay(Mat outputCrop, AriaDotMatrixCore.RecognitionResult result,
                                      int workW, int workH) {
        double scaleX = (double) outputCrop.cols() / workW;
        double scaleY = (double) outputCrop.rows() / workH;
        double cx = workW * 0.5;
        double cy = workH * 0.5;
        double rad = Math.toRadians(result.angleDeg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        boolean rotated = Math.abs(result.angleDeg) > 0.5;

        for (AriaDotMatrixCore.DetectedGlyph g : result.glyphs) {
            Point[] pts = new Point[]{
                    mapAriaPoint(g.x1, g.y1, cx, cy, cos, sin, rotated, scaleX, scaleY),
                    mapAriaPoint(g.x2, g.y1, cx, cy, cos, sin, rotated, scaleX, scaleY),
                    mapAriaPoint(g.x2, g.y2, cx, cy, cos, sin, rotated, scaleX, scaleY),
                    mapAriaPoint(g.x1, g.y2, cx, cy, cos, sin, rotated, scaleX, scaleY)
            };
            Scalar boxColor = g.symbol.equals(".") ? new Scalar(0, 255, 255) : new Scalar(255, 0, 255);
            for (int k = 0; k < 4; k++) {
                Imgproc.line(outputCrop, pts[k], pts[(k + 1) % 4], boxColor, 3);
            }
            Imgproc.putText(outputCrop, g.symbol,
                    new Point(pts[0].x, Math.max(24.0, pts[0].y - 6.0)),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 1.0, new Scalar(0, 255, 0), 2);
        }

        String label;
        if (result.text != null) {
            label = result.text;
        } else if (!result.rawText.isEmpty()) {
            label = String.format(Locale.US, "%s (%.1fd)", result.rawText, result.angleDeg);
        } else if (result.foundBlueDots) {
            label = String.format(Locale.US, "dots (%.1fd)", result.angleDeg);
        } else {
            label = "no blue";
        }
        Imgproc.putText(outputCrop, label,
                new Point(10.0, Math.max(40.0, outputCrop.rows() - 20.0)),
                Imgproc.FONT_HERSHEY_SIMPLEX, 1.5, new Scalar(128, 128, 255), 3);
    }

    private static Point mapAriaPoint(double x, double y, double cx, double cy,
                                      double cos, double sin, boolean rotated,
                                      double scaleX, double scaleY) {
        double sx = x;
        double sy = y;
        if (rotated) {
            double dx = x - cx;
            double dy = y - cy;
            sx = cx + dx * cos - dy * sin;
            sy = cy + dx * sin + dy * cos;
        }
        return new Point(sx * scaleX, sy * scaleY);
    }

    private void parseSevenSegment(Mat inputGray, Mat output, boolean debug) {
        Size inputSize = inputGray.size();

        /* We only process the center 2/3 of the image. */
        final double ROI_SIZE = 0.66;
        int roi_size = (int) (Math.min(inputSize.width, inputSize.height) * ROI_SIZE);
        Rect crop = new Rect(
                (int) (inputSize.width - roi_size) / 2, (int) (inputSize.height - roi_size) / 2,
                roi_size, roi_size);

        Mat grayCrop = null;
        Mat outputCrop = null;
        Mat thresh = null;
        Mat hierarchy = null;
        Mat int_thresh = null;
        List<MatOfPoint> cnts = new ArrayList<MatOfPoint>();
        try {
            grayCrop = inputGray.submat(crop);
            outputCrop = output.submat(crop);

            /* Blur, threshold and transform. */
            thresh = threshold(grayCrop, inputSize);

            /* Get contours */
            hierarchy = new Mat();
            Imgproc.findContours(thresh, cnts, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
            /* Draw contours for debugging. */
            if (debug)
                Imgproc.drawContours(outputCrop, cnts, -1, new Scalar(0, 128, 0), 2);

            /* Integral of threshold, used for fill ratio later. */
            int_thresh = new Mat();
            Imgproc.integral(thresh, int_thresh);

            LinkedList<TaggedRect> segments = findSegments(debug ? outputCrop : null, int_thresh, cnts);
            findDigits(debug ? outputCrop : null, segments);

            /* Draw guiding rectangle for the user. */
            int min_height = (int) (inputSize.height * MIN_ASSUMED_HEIGHT);
            int max_height = (int) (inputSize.height * MAX_ASSUMED_HEIGHT);
            Rect rect = new Rect(crop.x, (int) (inputSize.height - min_height) / 2, crop.width, min_height);
            Imgproc.rectangle(output, rect, new Scalar(255, 0, 0), (int) (0.005 * inputSize.width));
            rect = new Rect(crop.x, (int) (inputSize.height - max_height) / 2, crop.width, max_height);
            Imgproc.rectangle(output, rect, new Scalar(255, 0, 0), (int) (0.005 * inputSize.width));
        } finally {
            for (MatOfPoint c : cnts) {
                c.release();
            }
            if (int_thresh != null) int_thresh.release();
            if (hierarchy != null) hierarchy.release();
            if (thresh != null) thresh.release();
            if (outputCrop != null) outputCrop.release();
            if (grayCrop != null) grayCrop.release();
        }
    }

    /* Blur, threshold and transform. */
    /* inputSize is the original size before cropping. */
    private Mat threshold(Mat inputGray, Size inputSize) {
        Mat thresh = new Mat();
        int medianBlurSize = (int) (MEDIAN_BLUR_SIZE * inputSize.width);
        if ((medianBlurSize % 2) == 0)
            medianBlurSize += 1;
        Imgproc.medianBlur(inputGray, thresh, medianBlurSize);
        int blockSize = (int) (ADAPTIVE_THRESHOLD_SIZE * inputSize.width);
        if ((blockSize % 2) == 0)
            blockSize += 1;
        Imgproc.adaptiveThreshold(thresh, thresh, 255, Imgproc.ADAPTIVE_THRESH_MEAN_C,
                Imgproc.THRESH_BINARY, blockSize, 1);

        int kernelSize = 3;
        Mat element = new Mat(2 * kernelSize + 1, 2 * kernelSize + 1, CvType.CV_8U, new Scalar(0));
        for (int i = 0; i < element.rows(); i++) {
            element.put(i, i, 1.0);
            element.put(element.cols() - i - 1, i, 1.0);
        }
        Imgproc.morphologyEx(thresh, thresh, Imgproc.MORPH_OPEN, element, new Point(-1, -1), 2);
        element.release();

        return thresh;
    }

    private void findDigits(Mat output, LinkedList<TaggedRect> segments) {
        LinkedList<List<Rect>> groups = new LinkedList<List<Rect>>();

        // Extract digits (can most likely be optimized)
        for (TaggedRect r1 : segments) {
            if (r1.visited) continue;
            r1.visited = true;
            LinkedList<Rect> group = new LinkedList<>();
            group.add(r1);
            boolean added;
            do {
                added = false;
                for (TaggedRect r2 : segments) {
                    if (r2.visited) continue;
                    for (Rect r3 : group) {
                        if (!RectUtils.overlapCheck(r2, r3)) continue;
                        r2.visited = true;
                        added = true;
                        break;
                    }
                    if (r2.visited) // Add outside the loop to avoid concurrent modification
                        group.add(r2);
                }
            } while (added);
            groups.add(group);
        }

        // Now find out which digit it is based on segment location
        HashMap<Integer, String> digits = new HashMap<Integer, String>();
        for (List<Rect> group : groups) {
            Rect u = null;
            for (Rect r : group)
                u = RectUtils.union(u, r);
            if (output != null)
                Imgproc.rectangle(output, u, new Scalar(255, 0, 255), 5);
            int[] sigarray = new int[7];
            for (Rect r : group) {
                int sx = (int) Math.round(1.0 * (r.x - u.x) / u.width);
                int sy = (int) Math.round(2.0 * (r.y - u.y) / u.height);
                int idx;
                if (r.width > r.height)
                    idx = sy;
                else
                    idx = 3 + 2 * sy + sx;
                if (idx < 0 || idx >= sigarray.length) {
                    sigarray = null;
                    break;
                }
                sigarray[idx] = 1;
            }
            String digit = DIGITMAP.get(sigArrayToSig(sigarray));
            if (mExtraLogs)
                Log.d(TAG, "found digit: " + digit + " from " + Arrays.toString(sigarray));

            if (digit == null)
                continue;

            digits.put(u.x, digit);
        }

        // Sort digits by x position, and output parsed string.
        StringBuilder sb = new StringBuilder();
        ArrayList<Integer> keys = new ArrayList<Integer>(digits.keySet());
        Collections.sort(keys);
        for (int ux : keys)
            sb.append(digits.get(ux));
        String s = sb.toString();
        if (mExtraLogs)
            Log.d(TAG, "Parsed: <" + s + ">");

        if (output != null)
            Imgproc.putText(output, s, new Point(0, output.size().height),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 5, new Scalar(128, 128, 255), 5);

        recordParsedText(s);
    }

    private LinkedList<TaggedRect> findSegments(Mat output, Mat int_thresh, List<MatOfPoint> cnts) {
        LinkedList<TaggedRect> rectIgnore = new LinkedList<TaggedRect>();
        LinkedList<TaggedRect> rectGood = new LinkedList<TaggedRect>(); // Vertical and horizontal segments

        for (MatOfPoint c : cnts) {
            Rect rect = Imgproc.boundingRect(c);

            if (rect.width < 10 || rect.height < 10) {
                //rectIgnore.add(rect);
                //Log.d(TAG, "ignore too small: " + rect);
                continue;
            }

            double h = rect.height;
            double w = rect.width;
            double ratio = (w > h) ? w / h : h / w;

            if ((w > h && (ratio < MIN_VERT_SEGMENT_RATIO || ratio > MAX_VERT_SEGMENT_RATIO)) ||
                    (w <= h && (ratio < MIN_HORIZ_SEGMENT_RATIO || ratio > MAX_HORIZ_SEGMENT_RATIO))) {
                rectIgnore.add(new TaggedRect(rect));
                //Log.d(TAG, "ignore by ratio: " + rect + " / " + ratio);
                continue;
            }

            double area = RectUtils.sumRect(int_thresh, rect);
            double rect_area = rect.area();
            double fillratio = area / rect_area / 255;

            if (fillratio < MIN_FILL_RATIO) { // # Unlikely a segment/dot
                rectIgnore.add(new TaggedRect(rect));
                //Log.d(TAG, "ignore by fill ratio: " + rect + " // " + fillratio);
                continue;
            }

            /* Now expand a bit the rectangle to facilitate matching */
            final double EXPAND_RATIO = 1.0;
            if (w > h) {
                rect.x -= rect.height * EXPAND_RATIO / 2;
                rect.width += rect.height * EXPAND_RATIO;
            } else {
                rect.y -= rect.width * EXPAND_RATIO / 2;
                rect.height += rect.width * EXPAND_RATIO;
            }

            rectGood.add(new TaggedRect(rect));

            if (mExtraLogs)
                Log.d(TAG, "good: " + rect + " / " + ratio + " // " + fillratio);
        }

        if (output != null) {
            for (Rect rect : rectIgnore)
                Imgproc.rectangle(output, rect, new Scalar(127, 0, 0), 1);

            for (Rect rect : rectGood)
                Imgproc.rectangle(output, rect, new Scalar(0, 0, 255), 3);
        }

        return rectGood;
    }

    /** Segment to digit logic. **/
    private int sigArrayToSig(int[] sigarray) {
        if (sigarray == null)
            return -1;
        int sig = 0;
        for (int i : sigarray) {
            sig <<= 1;
            sig |= i;
        }
        return sig;
    }

    /* TODO: DIGITMAP could be static. */
    private void initDigitMap() {
        DIGITMAP = new HashMap<Integer, String>();
        DIGITMAP.put(sigArrayToSig(new int[]{1, 0, 1, 1, 1, 1, 1}), "0");
        DIGITMAP.put(sigArrayToSig(new int[]{0, 0, 0, 1, 0, 1, 0}), "1");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 1, 1, 0, 1, 1, 0}), "2");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 1, 1, 0, 1, 0, 1}), "3");
        DIGITMAP.put(sigArrayToSig(new int[]{0, 1, 0, 1, 1, 0, 1}), "4");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 1, 1, 1, 0, 0, 1}), "5");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 1, 1, 1, 0, 1, 1}), "6");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 0, 0, 0, 1, 0, 1}), "7");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 1, 1, 1, 1, 1, 1}), "8");
        DIGITMAP.put(sigArrayToSig(new int[]{1, 1, 1, 1, 1, 0, 1}), "9");
    }

    /*** Constants, some of those should be configurable. ***/
    private static final double ARIA_ROI_SIZE = 0.72;
    private static final int ARIA_MAX_ROI_DIM = 480;
    private static final int ARIA_PARSED_TEXT_ARRAY_GOOD = 5;

    /* TODO: Configurable? */
    private final double MEDIAN_BLUR_SIZE = 0.002; /* Meant to be 2px for 1000px input */
    private final double ADAPTIVE_THRESHOLD_SIZE = 0.030; /* Meant to be ~30px for 1000px input */
    /* /TODO */

    /* We want to find digits that take 20-35% of the image height. */
    private final double MIN_ASSUMED_HEIGHT = 0.20;
    private final double MAX_ASSUMED_HEIGHT = 0.35;

    /* Vertical segments tend to be about half the size. */
    /* TODO: Configurable. */
    private final double SEGMENT_VERT_HORIZ_RATIO = 0.5;
    /* Vertical segment aspect ratio. */
    private final double MIN_VERT_SEGMENT_RATIO = 1.67;
    private final double MAX_VERT_SEGMENT_RATIO = 2.67;
    /* Horizontal segment aspect ratio. */
    private final double MIN_HORIZ_SEGMENT_RATIO = 3.0;
    private final double MAX_HORIZ_SEGMENT_RATIO = 4.5;
    /* /TODO: Configurable */

    /* 0.9: Segments can be shorter than half the height */
    private final double MIN_VERT_SEGMENT_HEIGHT = MIN_ASSUMED_HEIGHT * 0.5 * 0.9;
    private final double MAX_VERT_SEGMENT_HEIGHT = MAX_ASSUMED_HEIGHT * 0.5;

    private final double MIN_HORIZ_SEGMENT_HEIGHT = MIN_VERT_SEGMENT_HEIGHT * SEGMENT_VERT_HORIZ_RATIO;
    private final double MAX_HORIZ_SEGMENT_HEIGHT = MAX_ASSUMED_HEIGHT * SEGMENT_VERT_HORIZ_RATIO / 0.8;

    /* TODO: Configurable. */
    private final double MIN_FILL_RATIO = 0.7;

    /* Keep the last 30 read-outs. */
    private final int PARSED_TEXT_ARRAY_SIZE = 30;
    /* Consider the readout good if 10 of them are identical. */
    private final int PARSED_TEXT_ARRAY_GOOD = 10;

    /*** End of constants. ***/
}


class TaggedRect extends Rect {
    public boolean visited = false;

    TaggedRect(Rect r) { this(r, false); }
    TaggedRect(Rect r, boolean visited) {
        super(r.x, r.y, r.width, r.height); this.visited = visited;
    }
}

class RectUtils {
    public static double sumRect(Mat int_thresh, Rect rect) {
        return int_thresh.get(rect.y + rect.height, rect.x + rect.width)[0]
                - int_thresh.get(rect.y + rect.height, rect.x)[0]
                - int_thresh.get(rect.y, rect.x + rect.width)[0]
                + int_thresh.get(rect.y, rect.x)[0];
    }

    public static Rect overlapRaw(Rect a, Rect b) {
        int x = Math.max(a.x, b.x);
        int y = Math.max(a.y, b.y);
        int width = Math.min(a.x + a.width, b.x + b.width) - x;
        int height = Math.min(a.y + a.height, b.y + b.height) - y;

        return new Rect(x, y, width, height);
    }

    public static boolean overlapCheck(Rect a, Rect b) {
        Rect o = overlapRaw(a, b);
        return (o.width >= 0 && o.height >= 0);
    }

    public static Rect union(Rect a, Rect b) {
        if (a == null) return b;
        if (b == null) return a;

        int x = Math.min(a.x, b.x);
        int y = Math.min(a.y, b.y);
        int width = Math.max(a.x + a.width, b.x + b.width) - x;
        int height = Math.max(a.y + a.height, b.y + b.height) - y;

        return new Rect(x, y, width, height);
    }
}
