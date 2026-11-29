package com.example.dishcision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.List;

/**
 * Khung story 9:16 kiểu Instagram/Messenger. Mỗi thứ trên khung là một lớp: ảnh, chữ, nhãn dán (emoji).
 * Chạm để chọn, kéo 1 ngón để dời, kẹp 2 ngón để phóng/thu và xoay. Kéo chữ/nhãn dán xuống thùng rác để xóa.
 * Có chế độ vẽ tay (nét vẽ nằm trên cùng) và bố cục ghép ảnh (mỗi ảnh nằm trong một ô cắt).
 */
public class StoryCanvasView extends View {

    public interface OnSelectListener {
        /** index = lớp đang chọn, -1 nếu không còn lớp nào. */
        void onSelect(int index);
    }

    public interface OnTextTapListener {
        /** Chạm lại vào chữ đang chọn để sửa. */
        void onTextTap(int index);
    }

    /** Ảnh chụp 1 lớp để vẽ ra file khi đăng. */
    public static class LayerInfo {
        public Uri uri;       // != null: ảnh, cần giải mã lại độ phân giải cao
        public Bitmap bmp;    // chữ/nhãn dán dùng bitmap này
        public float[] state; // ma trận đơn vị-ảnh [0,1]² → khung
        public float[] clip;  // ô cắt (tỉ lệ 0..1: trái, trên, phải, dưới) hoặc null
    }

    private static final float MAX_ZOOM = 5f;
    private static final float MIN_WIDTH_FRAC = 0.15f;
    private static final float BASE_W = 1080f; // chữ/nhãn dán vẽ theo bề rộng ảnh xuất

    private static class Layer {
        Bitmap bmp;
        final Matrix m = new Matrix(); // pixel bitmap → khung
        Uri uri;                       // != null: ảnh
        String text;                   // != null: chữ
        int color;
        boolean textBg;
        float[] clip;                  // tỉ lệ khung hoặc null
        boolean placed;

        boolean isPhoto() { return uri != null; }
    }

    private static class Stroke {
        final Path path;
        final int color;
        final float width;
        Stroke(Path p, int c, float w) { path = p; color = c; width = w; }
    }

    private final List<Layer> layers = new ArrayList<>();
    private final List<Stroke> strokes = new ArrayList<>();
    private final ScaleGestureDetector scaleDetector;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trashFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trashIcon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int slop;

    private OnSelectListener listener;
    private OnTextTapListener textListener;
    private int selected = -1;
    private boolean edited = false;
    private float lastX, lastY, downX, downY, lastAngle;
    private int activePointer = -1;
    private boolean moved, wasSelectedOnDown;
    private boolean trashVisible, overTrash;

    private boolean drawMode = false;
    private int brushColor = 0xFFFFFFFF;
    private float brushWidth;
    private Path currentPath;
    private float pathX, pathY;

    public StoryCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        brushWidth = 8 * density;
        outline.setStyle(Paint.Style.STROKE);
        outline.setColor(0xFFFFFFFF);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        trashIcon.setStyle(Paint.Style.STROKE);
        trashIcon.setColor(0xFFFFFFFF);
        trashIcon.setStrokeCap(Paint.Cap.ROUND);
        trashIcon.setStrokeWidth(2 * density);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                Layer l = current();
                if (l == null) return false;
                float cur = scaleOf(l.m);
                float min = MIN_WIDTH_FRAC * getWidth() / l.bmp.getWidth();
                float max = l.isPhoto() ? coverScale(l.bmp) * MAX_ZOOM : 3f * getWidth() / l.bmp.getWidth();
                float f = Math.max(min, Math.min(cur * d.getScaleFactor(), max)) / cur;
                l.m.postScale(f, f, d.getFocusX(), d.getFocusY());
                keepInside(l);
                edited = true;
                invalidate();
                return true;
            }
        });
    }

    // ---------- API cho Activity ----------

    public void setOnSelectListener(OnSelectListener l) { listener = l; }

    public void setOnTextTapListener(OnTextTapListener l) { textListener = l; }

    /** Thêm ảnh làm lớp trên cùng và chọn nó. */
    public void addPhoto(Bitmap bmp, Uri uri) {
        Layer l = new Layer();
        l.bmp = bmp;
        l.uri = uri;
        // ảnh luôn nằm dưới chữ và nhãn dán: chèn ngay sau ảnh cuối cùng
        int pos = 0;
        for (int i = 0; i < layers.size(); i++) if (layers.get(i).isPhoto()) pos = i + 1;
        addLayer(l, pos);
    }

    public void addText(String text, int color, boolean bg) {
        Layer l = new Layer();
        l.text = text;
        l.color = color;
        l.textBg = bg;
        l.bmp = makeTextBitmap(text, color, bg);
        addLayer(l);
    }

    public void addSticker(String emoji) {
        Layer l = new Layer();
        l.bmp = makeEmojiBitmap(emoji);
        addLayer(l);
    }

    /** Sửa chữ của lớp chữ, giữ nguyên tâm, cỡ và góc xoay. */
    public void updateText(int index, String text, int color, boolean bg) {
        if (index < 0 || index >= layers.size() || layers.get(index).text == null) return;
        Layer l = layers.get(index);
        Bitmap nb = makeTextBitmap(text, color, bg);
        l.m.preTranslate((l.bmp.getWidth() - nb.getWidth()) / 2f, (l.bmp.getHeight() - nb.getHeight()) / 2f);
        l.bmp = nb;
        l.text = text;
        l.color = color;
        l.textBg = bg;
        edited = true;
        invalidate();
    }

    public void removeLayer(int index) {
        if (index < 0 || index >= layers.size()) return;
        layers.remove(index);
        selected = -2; // buộc báo lại dù chỉ số trùng
        setSelected(layers.isEmpty() ? -1 : Math.min(index, layers.size() - 1));
    }

    public void select(int index) {
        if (index >= 0 && index < layers.size()) setSelected(index);
    }

    public int selectedIndex() { return selected; }

    public int layerCount() { return layers.size(); }

    public int photoCount() {
        int n = 0;
        for (Layer l : layers) if (l.isPhoto()) n++;
        return n;
    }

    public boolean isPhotoLayer(int i) { return layers.get(i).isPhoto(); }

    public Uri layerUri(int i) { return layers.get(i).uri; }

    public Uri firstPhotoUri() {
        for (Layer l : layers) if (l.isPhoto()) return l.uri;
        return null;
    }

    public boolean isTextLayer(int i) { return i >= 0 && i < layers.size() && layers.get(i).text != null; }

    public String layerText(int i) { return layers.get(i).text; }

    public int layerTextColor(int i) { return layers.get(i).color; }

    public boolean layerTextBg(int i) { return layers.get(i).textBg; }

    /** Có chỉnh gì chưa (hoặc nhiều lớp/nét vẽ) → phải ghép lại thành 1 ảnh khi đăng. */
    public boolean isEdited() {
        return edited || layers.size() > 1 || !strokes.isEmpty();
    }

    // ----- vẽ tay -----

    public void setDrawMode(boolean on) {
        drawMode = on;
        currentPath = null;
        invalidate();
    }

    public void setBrush(int color, float widthDp) {
        brushColor = color;
        brushWidth = widthDp * density;
    }

    public void undoStroke() {
        if (!strokes.isEmpty()) {
            strokes.remove(strokes.size() - 1);
            invalidate();
        }
    }

    // ----- bố cục -----

    public static String[] layoutNames(int n) {
        switch (n) {
            case 2: return new String[]{"Trên / dưới", "Trái / phải"};
            case 3: return new String[]{"1 trên, 2 dưới", "3 hàng", "1 trái, 2 phải"};
            case 4: return new String[]{"Lưới 2×2", "4 hàng"};
            case 5: return new String[]{"2 trên, 3 dưới", "5 hàng"};
            default: return new String[0];
        }
    }

    private static float[][] rows(int n) {
        float[][] c = new float[n][];
        for (int i = 0; i < n; i++) c[i] = new float[]{0, i / (float) n, 1, (i + 1) / (float) n};
        return c;
    }

    public static float[][] layoutCells(int n, int option) {
        switch (n) {
            case 2:
                return option == 0
                        ? new float[][]{{0, 0, 1, .5f}, {0, .5f, 1, 1}}
                        : new float[][]{{0, 0, .5f, 1}, {.5f, 0, 1, 1}};
            case 3:
                if (option == 0) return new float[][]{{0, 0, 1, .5f}, {0, .5f, .5f, 1}, {.5f, .5f, 1, 1}};
                if (option == 1) return rows(3);
                return new float[][]{{0, 0, .5f, 1}, {.5f, 0, 1, .5f}, {.5f, .5f, 1, 1}};
            case 4:
                return option == 0
                        ? new float[][]{{0, 0, .5f, .5f}, {.5f, 0, 1, .5f}, {0, .5f, .5f, 1}, {.5f, .5f, 1, 1}}
                        : rows(4);
            case 5:
                float t = 1f / 3f;
                return option == 0
                        ? new float[][]{{0, 0, .5f, .5f}, {.5f, 0, 1, .5f}, {0, .5f, t, 1}, {t, .5f, 2 * t, 1}, {2 * t, .5f, 1, 1}}
                        : rows(5);
            default:
                return null;
        }
    }

    /** Xếp các ảnh vào ô theo thứ tự; cells == null: bỏ ô cắt, trả về dạng tự do. */
    public void applyLayout(float[][] cells) {
        int k = 0;
        for (Layer l : layers) {
            if (!l.isPhoto()) continue;
            if (cells == null || k >= cells.length) {
                l.clip = null;
                place(l, k);
            } else {
                l.clip = cells[k].clone();
                float w = getWidth(), h = getHeight();
                float cw = (cells[k][2] - cells[k][0]) * w, ch = (cells[k][3] - cells[k][1]) * h;
                float bw = l.bmp.getWidth(), bh = l.bmp.getHeight();
                float s = Math.max(cw / bw, ch / bh);
                float cx = (cells[k][0] + cells[k][2]) / 2f * w, cy = (cells[k][1] + cells[k][3]) / 2f * h;
                l.m.reset();
                l.m.postScale(s, s);
                l.m.postTranslate(cx - bw * s / 2f, cy - bh * s / 2f);
            }
            k++;
        }
        edited = true;
        invalidate();
    }

    // ----- xuất ảnh -----

    public List<LayerInfo> snapshot() {
        List<LayerInfo> out = new ArrayList<>();
        for (Layer l : layers) {
            LayerInfo i = new LayerInfo();
            i.uri = l.uri;
            i.bmp = l.bmp;
            Matrix m = new Matrix(l.m);
            m.preScale(l.bmp.getWidth(), l.bmp.getHeight());
            i.state = new float[9];
            m.getValues(i.state);
            i.clip = l.clip == null ? null : l.clip.clone();
            out.add(i);
        }
        return out;
    }

    /** Nét vẽ ra ảnh trong suốt outW×outH, hoặc null nếu chưa vẽ gì. */
    public Bitmap renderStrokes(int outW, int outH) {
        if (strokes.isEmpty()) return null;
        Bitmap b = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        drawStrokesOn(new Canvas(b), outW / (float) getWidth());
        return b;
    }

    /** Vẽ 1 lớp vào canvas đích outW×outH, từ ma trận đơn vị-ảnh [state] đo ở khung rộng viewW. */
    public static void drawLayer(Canvas c, Bitmap src, float[] state, float[] clip, int viewW, int outW, int outH) {
        c.save();
        if (clip != null) c.clipRect(clip[0] * outW, clip[1] * outH, clip[2] * outW, clip[3] * outH);
        Matrix m = new Matrix();
        m.setValues(state);
        m.preScale(1f / src.getWidth(), 1f / src.getHeight());
        m.postScale(outW / (float) viewW, outW / (float) viewW);
        c.drawBitmap(src, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        c.restore();
    }

    // ---------- bitmap chữ / emoji ----------

    private static boolean isDark(int color) {
        double lum = (0.299 * ((color >> 16) & 0xFF) + 0.587 * ((color >> 8) & 0xFF) + 0.114 * (color & 0xFF)) / 255.0;
        return lum < 0.5;
    }

    static Bitmap makeTextBitmap(String text, int color, boolean bg) {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(88);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setColor(bg ? (isDark(color) ? 0xFFFFFFFF : 0xFF000000) : color);
        if (!bg) tp.setShadowLayer(8, 0, 2, 0x99000000);
        final int maxW = 900;
        StaticLayout probe = StaticLayout.Builder.obtain(text, 0, text.length(), tp, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
        int tw = 1;
        for (int i = 0; i < probe.getLineCount(); i++) tw = Math.max(tw, (int) Math.ceil(probe.getLineWidth(i)));
        StaticLayout sl = StaticLayout.Builder.obtain(text, 0, text.length(), tp, tw)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
        int pad = bg ? 36 : 24;
        Bitmap b = Bitmap.createBitmap(tw + 2 * pad, sl.getHeight() + 2 * pad, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        if (bg) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            c.drawRoundRect(0, 0, b.getWidth(), b.getHeight(), 36, 36, p);
        }
        c.translate(pad, pad);
        sl.draw(c);
        return b;
    }

    static Bitmap makeEmojiBitmap(String emoji) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(280);
        p.setTextAlign(Paint.Align.CENTER);
        Bitmap b = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888);
        Paint.FontMetrics fm = p.getFontMetrics();
        new Canvas(b).drawText(emoji, 180, 180 - (fm.ascent + fm.descent) / 2f, p);
        return b;
    }

    // ---------- nội bộ ----------

    private void addLayer(Layer l) {
        addLayer(l, layers.size());
    }

    private void addLayer(Layer l, int pos) {
        layers.add(pos, l);
        placeLayer(l);
        selected = -2; // chỉ số các lớp phía sau đã dời: buộc báo lại
        setSelected(pos);
    }

    private void setSelected(int index) {
        boolean changed = index != selected;
        selected = index;
        invalidate();
        if (changed && listener != null) listener.onSelect(index);
    }

    private Layer current() {
        return selected >= 0 && selected < layers.size() ? layers.get(selected) : null;
    }

    private float coverScale(Bitmap b) {
        return Math.max(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
    }

    private static float scaleOf(Matrix m) {
        float[] v = new float[9];
        m.getValues(v);
        return (float) Math.hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y]);
    }

    private void placeLayer(Layer l) {
        if (getWidth() == 0) return;
        l.placed = true;
        if (l.isPhoto()) {
            int ord = 0;
            for (Layer o : layers) {
                if (o == l) break;
                if (o.isPhoto()) ord++;
            }
            place(l, ord);
        } else {
            // chữ/nhãn dán: 1 pixel bitmap = 1 pixel ảnh xuất, thu theo khung; không rộng quá 90%
            float w = getWidth(), h = getHeight();
            float s = Math.min(w / BASE_W, 0.9f * w / l.bmp.getWidth());
            l.m.reset();
            l.m.postScale(s, s);
            l.m.postTranslate((w - l.bmp.getWidth() * s) / 2f, (h - l.bmp.getHeight() * s) / 2f);
        }
    }

    /** Ảnh đầu phủ kín khung; ảnh sau rộng ~60% khung, lệch nhẹ để không chồng khít. */
    private void place(Layer l, int photoOrdinal) {
        if (getWidth() == 0) return;
        float w = getWidth(), h = getHeight();
        float bw = l.bmp.getWidth(), bh = l.bmp.getHeight();
        float s;
        float cx = w / 2f, cy = h / 2f;
        if (photoOrdinal == 0) {
            s = coverScale(l.bmp);
        } else {
            s = Math.min(0.6f * w / bw, 0.4f * h / bh);
            int k = (photoOrdinal + 1) % 3 - 1;
            cx += k * 0.1f * w;
            cy += k * 0.12f * h;
        }
        l.m.reset();
        l.m.postScale(s, s);
        l.m.postTranslate(cx - bw * s / 2f, cy - bh * s / 2f);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (oldw == 0) {
            for (Layer l : layers) if (!l.placed) placeLayer(l);
        }
    }

    /** Giữ tâm lớp trong khung để không kéo mất hẳn ra ngoài. */
    private void keepInside(Layer l) {
        float[] c = {l.bmp.getWidth() / 2f, l.bmp.getHeight() / 2f};
        l.m.mapPoints(c);
        float dx = Math.max(0, Math.min(c[0], getWidth())) - c[0];
        float dy = Math.max(0, Math.min(c[1], getHeight())) - c[1];
        l.m.postTranslate(dx, dy);
    }

    private float trashX() { return getWidth() / 2f; }

    private float trashY() { return getHeight() - 110 * density; }

    private void drawStrokesOn(Canvas c, float k) {
        c.save();
        c.scale(k, k);
        for (Stroke s : strokes) {
            strokePaint.setColor(s.color);
            strokePaint.setStrokeWidth(s.width);
            c.drawPath(s.path, strokePaint);
        }
        c.restore();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xFF000000);
        float w = getWidth(), h = getHeight();
        for (Layer l : layers) {
            canvas.save();
            if (l.clip != null) canvas.clipRect(l.clip[0] * w, l.clip[1] * h, l.clip[2] * w, l.clip[3] * h);
            canvas.drawBitmap(l.bmp, l.m, bitmapPaint);
            canvas.restore();
        }
        drawStrokesOn(canvas, 1f);
        if (currentPath != null) {
            strokePaint.setColor(brushColor);
            strokePaint.setStrokeWidth(brushWidth);
            canvas.drawPath(currentPath, strokePaint);
        }
        Layer sel = current();
        if (!drawMode && sel != null && layers.size() > 1) {
            outline.setStrokeWidth(2 * density / scaleOf(sel.m));
            canvas.save();
            if (sel.clip != null) canvas.clipRect(sel.clip[0] * w, sel.clip[1] * h, sel.clip[2] * w, sel.clip[3] * h);
            canvas.concat(sel.m);
            canvas.drawRect(0, 0, sel.bmp.getWidth(), sel.bmp.getHeight(), outline);
            canvas.restore();
        }
        if (trashVisible) {
            float cx = trashX(), cy = trashY();
            float r = 26 * density * (overTrash ? 1.3f : 1f);
            trashFill.setColor(overTrash ? 0xFFFF3B30 : 0x99000000);
            canvas.drawCircle(cx, cy, r, trashFill);
            float s = r * 0.45f;
            canvas.drawRect(cx - s * 0.7f, cy - s * 0.4f, cx + s * 0.7f, cy + s * 0.9f, trashIcon);
            canvas.drawLine(cx - s, cy - s * 0.4f, cx + s, cy - s * 0.4f, trashIcon);
            canvas.drawLine(cx - s * 0.3f, cy - s * 0.8f, cx + s * 0.3f, cy - s * 0.8f, trashIcon);
        }
    }

    /** Lớp trên cùng nằm dưới ngón tay (tôn trọng ô cắt), -1 nếu không trúng lớp nào. */
    private int hit(float x, float y) {
        Matrix inv = new Matrix();
        float[] p = new float[2];
        float w = getWidth(), h = getHeight();
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            if (l.clip != null && (x < l.clip[0] * w || x > l.clip[2] * w || y < l.clip[1] * h || y > l.clip[3] * h)) continue;
            if (!l.m.invert(inv)) continue;
            p[0] = x;
            p[1] = y;
            inv.mapPoints(p);
            if (p[0] >= 0 && p[1] >= 0 && p[0] <= l.bmp.getWidth() && p[1] <= l.bmp.getHeight()) return i;
        }
        return -1;
    }

    private static float angle(MotionEvent e) {
        return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (drawMode) return handleDraw(e);
        if (layers.isEmpty()) return super.onTouchEvent(e);
        scaleDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                int h = hit(e.getX(), e.getY());
                wasSelectedOnDown = h >= 0 && h == selected;
                if (h >= 0) setSelected(h);
                activePointer = e.getPointerId(0);
                lastX = downX = e.getX();
                lastY = downY = e.getY();
                moved = false;
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() == 2) lastAngle = angle(e);
                moved = true;
                break;
            case MotionEvent.ACTION_MOVE: {
                Layer l = current();
                if (l == null) break;
                if (e.getPointerCount() == 2) {
                    float a = angle(e);
                    float da = a - lastAngle;
                    if (da > 180) da -= 360;
                    else if (da < -180) da += 360;
                    l.m.postRotate(da, (e.getX(0) + e.getX(1)) / 2f, (e.getY(0) + e.getY(1)) / 2f);
                    lastAngle = a;
                    keepInside(l);
                    edited = true;
                    invalidate();
                } else if (!scaleDetector.isInProgress() && e.getPointerCount() == 1) {
                    int i = e.findPointerIndex(activePointer);
                    if (i < 0) break;
                    l.m.postTranslate(e.getX(i) - lastX, e.getY(i) - lastY);
                    lastX = e.getX(i);
                    lastY = e.getY(i);
                    keepInside(l);
                    edited = true;
                    if (Math.hypot(lastX - downX, lastY - downY) > slop) moved = true;
                    if (moved && !l.isPhoto()) {
                        trashVisible = true;
                        overTrash = Math.hypot(lastX - trashX(), lastY - trashY()) < 56 * density;
                    }
                    invalidate();
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                // đặt lại điểm bám để lớp không nhảy khi nhấc 1 trong 2 ngón
                int idx = e.getActionIndex() == 0 ? 1 : 0;
                if (idx < e.getPointerCount()) {
                    activePointer = e.getPointerId(idx);
                    lastX = e.getX(idx);
                    lastY = e.getY(idx);
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                Layer cur = current();
                boolean del = trashVisible && overTrash;
                trashVisible = false;
                overTrash = false;
                if (del && cur != null && !cur.isPhoto()) {
                    removeLayer(selected);
                } else {
                    if (!moved && wasSelectedOnDown && cur != null && cur.text != null && textListener != null) {
                        textListener.onTextTap(selected);
                    }
                    invalidate();
                }
                performClick();
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                trashVisible = false;
                overTrash = false;
                invalidate();
                break;
            default:
                break;
        }
        return true;
    }

    private boolean handleDraw(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                currentPath = new Path();
                currentPath.moveTo(x, y);
                currentPath.lineTo(x + 0.1f, y); // chạm 1 điểm vẫn ra chấm
                pathX = x;
                pathY = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (currentPath != null) {
                    currentPath.quadTo(pathX, pathY, (x + pathX) / 2f, (y + pathY) / 2f);
                    pathX = x;
                    pathY = y;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (currentPath != null) {
                    currentPath.lineTo(x, y);
                    strokes.add(new Stroke(currentPath, brushColor, brushWidth));
                    currentPath = null;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                currentPath = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
