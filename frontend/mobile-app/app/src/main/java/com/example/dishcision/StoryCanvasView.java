package com.example.dishcision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.appcompat.widget.AppCompatImageView;

/**
 * Khung ảnh story: kẹp 2 ngón để phóng to/thu nhỏ, kéo để dời ảnh.
 * Mặc định ảnh phủ kín khung (cover); thu nhỏ tối đa tới vừa khung (contain), phóng tối đa 5x cover.
 */
public class StoryCanvasView extends AppCompatImageView {

    private static final float MAX_ZOOM = 5f;

    private final Matrix matrix = new Matrix();
    private final ScaleGestureDetector scaleDetector;
    private Bitmap bitmap;
    private float lastX, lastY;
    private int activePointer = -1;
    private boolean edited = false;
    private float[] pendingState;

    public StoryCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                if (bitmap == null) return false;
                float cur = currentScale();
                float target = Math.max(minScale(), Math.min(cur * d.getScaleFactor(), coverScale() * MAX_ZOOM));
                float f = target / cur;
                matrix.postScale(f, f, d.getFocusX(), d.getFocusY());
                clampAndApply();
                edited = true;
                return true;
            }
        });
    }

    /** Đặt ảnh mới; state != null thì khôi phục vị trí đã chỉnh (xem {@link #getState()}). */
    public void setPhoto(Bitmap bmp, float[] state) {
        bitmap = bmp;
        pendingState = state;
        setImageBitmap(bmp);
        post(this::applyInitial);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyInitial();
    }

    private void applyInitial() {
        if (bitmap == null || getWidth() == 0) return;
        if (pendingState != null) {
            // state là ma trận đơn vị-ảnh → khung, nhân 1/kích thước bitmap để dùng với bitmap hiện có
            matrix.setValues(pendingState);
            matrix.preScale(1f / bitmap.getWidth(), 1f / bitmap.getHeight());
            edited = true;
            pendingState = null;
        } else {
            float s = coverScale();
            matrix.reset();
            matrix.postScale(s, s);
            matrix.postTranslate((getWidth() - bitmap.getWidth() * s) / 2f, (getHeight() - bitmap.getHeight() * s) / 2f);
            edited = false;
        }
        clampAndApply();
    }

    private float coverScale() {
        return Math.max(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
    }

    private float minScale() {
        return Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
    }

    private float currentScale() {
        float[] v = new float[9];
        matrix.getValues(v);
        return v[Matrix.MSCALE_X];
    }

    private void clampAndApply() {
        RectF r = new RectF(0, 0, bitmap.getWidth(), bitmap.getHeight());
        matrix.mapRect(r);
        float dx = 0, dy = 0;
        if (r.width() <= getWidth()) dx = (getWidth() - r.width()) / 2f - r.left;
        else if (r.left > 0) dx = -r.left;
        else if (r.right < getWidth()) dx = getWidth() - r.right;
        if (r.height() <= getHeight()) dy = (getHeight() - r.height()) / 2f - r.top;
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < getHeight()) dy = getHeight() - r.bottom;
        matrix.postTranslate(dx, dy);
        setImageMatrix(matrix);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null) return super.onTouchEvent(e);
        scaleDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                activePointer = e.getPointerId(0);
                lastX = e.getX();
                lastY = e.getY();
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && e.getPointerCount() == 1) {
                    int i = e.findPointerIndex(activePointer);
                    if (i < 0) break;
                    float dx = e.getX(i) - lastX, dy = e.getY(i) - lastY;
                    lastX = e.getX(i);
                    lastY = e.getY(i);
                    matrix.postTranslate(dx, dy);
                    clampAndApply();
                    edited = true;
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // đặt lại điểm bám để ảnh không nhảy khi nhấc 1 trong 2 ngón
                int idx = e.getActionIndex() == 0 ? 1 : 0;
                if (e.getPointerCount() > 1 && idx < e.getPointerCount()) {
                    activePointer = e.getPointerId(idx);
                    lastX = e.getX(idx);
                    lastY = e.getY(idx);
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    public boolean isEdited() {
        return edited;
    }

    /** Ma trận đơn vị-ảnh [0,1]² → khung (9 giá trị), độc lập độ phân giải bitmap. */
    public float[] getState() {
        if (bitmap == null) return null;
        Matrix m = new Matrix(matrix);
        m.preScale(bitmap.getWidth(), bitmap.getHeight());
        float[] v = new float[9];
        m.getValues(v);
        return v;
    }

    public int canvasWidth() {
        return getWidth();
    }

    /**
     * Vẽ vùng đang thấy trong khung ra ảnh outW×outH (nền đen), từ ma trận đơn vị-ảnh [state] đo ở khung rộng viewW.
     */
    public static Bitmap render(Bitmap src, float[] state, int viewW, int outW, int outH) {
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        c.drawColor(0xFF000000);
        Matrix m = new Matrix();
        m.setValues(state);
        m.preScale(1f / src.getWidth(), 1f / src.getHeight());
        m.postScale(outW / (float) viewW, outW / (float) viewW);
        c.drawBitmap(src, m, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        return out;
    }
}
