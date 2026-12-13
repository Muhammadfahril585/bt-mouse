package com.fahril.btmouse;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/**
 * Area sentuh bergambar mouse.
 *
 * Gerakan:
 *  - 1 jari geser          = gerakkan kursor
 *  - 1 jari ketuk          = klik kiri (dua kali cepat = klik ganda)
 *  - 1 jari tahan 0,45 dtk = drag (tombol kiri terkunci, ketuk lagi untuk lepas)
 *  - 2 jari geser          = gulir vertikal + horizontal
 *  - 2 jari ketuk          = klik kanan
 *  - 3 jari ketuk          = klik tengah
 */
public class MousePadView extends View {

    public static final int LEFT = 1;
    public static final int RIGHT = 2;
    public static final int MIDDLE = 4;

    public interface Listener {
        void onMove(int dx, int dy);

        void onScroll(int wheel, int pan);

        void onDown(int mask);

        void onUp(int mask);

        void onClick(int mask);

        void onHint(String hint);
    }

    private static final long LONG_PRESS_MS = 450;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final float density;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bodyPath = new Path();
    private final RectF bodyRect = new RectF();

    private Listener listener;
    private float speed = 1.5f;

    private float downX;
    private float downY;
    private float lastX;
    private float lastY;
    private long downTime;
    private boolean moved;
    private int maxPointers = 1;
    private boolean touching;
    private float touchX;
    private float touchY;

    private float scrollBaseX;
    private float scrollBaseY;
    private boolean scrollBaseValid;
    private float scrollAccX;
    private float scrollAccY;

    private float remX;
    private float remY;

    private boolean dragLocked;
    private boolean leftGlow;
    private boolean rightGlow;
    private boolean middleGlow;

    public MousePadView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setFocusable(true);
        hintPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setSpeed(float multiplier) {
        speed = multiplier;
    }

    /** Menyalakan sorot tombol saat tombol bawah ditekan. */
    public void setButtons(int mask) {
        boolean l = (mask & LEFT) != 0;
        boolean r = (mask & RIGHT) != 0;
        boolean m = (mask & MIDDLE) != 0;
        if (l != leftGlow || r != rightGlow || m != middleGlow) {
            leftGlow = l;
            rightGlow = r;
            middleGlow = m;
            invalidate();
        }
    }

    private float dp(float value) {
        return value * density;
    }

    // ------------------------------------------------------------- sentuhan

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (moved || !touching || listener == null) {
                return;
            }
            dragLocked = true;
            listener.onDown(LEFT);
            listener.onHint("Drag aktif — ketuk sekali untuk melepas");
            invalidate();
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (listener == null) {
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                downX = lastX = touchX = event.getX();
                downY = lastY = touchY = event.getY();
                downTime = event.getEventTime();
                moved = false;
                maxPointers = 1;
                scrollBaseValid = false;
                scrollAccX = 0;
                scrollAccY = 0;
                remX = 0;
                remY = 0;
                ui.postDelayed(longPress, LONG_PRESS_MS);
                invalidate();
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                maxPointers = Math.max(maxPointers, event.getPointerCount());
                moved = true;
                ui.removeCallbacks(longPress);
                scrollBaseValid = false;
                scrollAccX = 0;
                scrollAccY = 0;
                touchX = event.getX();
                touchY = event.getY();
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                touchX = event.getX();
                touchY = event.getY();
                if (event.getPointerCount() >= 2) {
                    float cx = (event.getX(0) + event.getX(1)) / 2f;
                    float cy = (event.getY(0) + event.getY(1)) / 2f;
                    if (scrollBaseValid) {
                        scrollAccY += cy - scrollBaseY;
                        scrollAccX += cx - scrollBaseX;
                        flushScroll();
                    }
                    scrollBaseX = cx;
                    scrollBaseY = cy;
                    scrollBaseValid = true;
                    moved = true;
                } else {
                    float x = event.getX();
                    float y = event.getY();
                    float dx = x - lastX;
                    float dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    if (!moved && (Math.abs(x - downX) > dp(6) || Math.abs(y - downY) > dp(6))) {
                        moved = true;
                        ui.removeCallbacks(longPress);
                    }
                    if (moved) {
                        remX += dx * speed;
                        remY += dy * speed;
                        int ix = (int) remX;
                        int iy = (int) remY;
                        remX -= ix;
                        remY -= iy;
                        if (ix != 0 || iy != 0) {
                            listener.onMove(ix, iy);
                        }
                    }
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                ui.removeCallbacks(longPress);
                touching = false;
                if (!moved) {
                    if (maxPointers >= 3) {
                        listener.onClick(MIDDLE);
                    } else if (maxPointers == 2) {
                        listener.onClick(RIGHT);
                    } else if (dragLocked) {
                        dragLocked = false;
                        listener.onUp(LEFT);
                        listener.onHint("Drag dilepas");
                    } else {
                        listener.onClick(LEFT);
                    }
                }
                moved = false;
                invalidate();
                return true;

            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(longPress);
                touching = false;
                moved = false;
                if (dragLocked) {
                    dragLocked = false;
                    listener.onUp(LEFT);
                }
                invalidate();
                return true;

            default:
                return true;
        }
    }

    private void flushScroll() {
        float step = dp(24);
        int guard = 0;
        while (Math.abs(scrollAccY) >= step && guard++ < 8) {
            int dir = scrollAccY > 0 ? 1 : -1;
            listener.onScroll(-dir, 0);
            scrollAccY -= dir * step;
        }
        guard = 0;
        while (Math.abs(scrollAccX) >= step && guard++ < 8) {
            int dir = scrollAccX > 0 ? 1 : -1;
            listener.onScroll(0, dir);
            scrollAccX -= dir * step;
        }
    }

    // --------------------------------------------------------------- gambar

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();

        bgPaint.setShader(new LinearGradient(0, 0, 0, h,
                0xFF0E1116, 0xFF171E28, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, bgPaint);

        float bodyH = Math.min(h * 0.62f, w * 1.15f);
        float bodyW = bodyH * 0.60f;
        float cx = w / 2f;
        float cy = h * 0.44f;
        float radius = bodyW / 2f;
        bodyRect.set(cx - bodyW / 2f, cy - bodyH / 2f, cx + bodyW / 2f, cy + bodyH / 2f);

        // bayangan
        bodyPaint.setShader(null);
        bodyPaint.setColor(0x40000000);
        canvas.drawRoundRect(bodyRect.left + dp(2), bodyRect.top + dp(12),
                bodyRect.right + dp(2), bodyRect.bottom + dp(12), radius, radius, bodyPaint);

        // badan mouse
        bodyPaint.setShader(new LinearGradient(bodyRect.left, bodyRect.top,
                bodyRect.right, bodyRect.bottom,
                0xFFF8FBFF, 0xFFB3C0D0, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(bodyRect, radius, radius, bodyPaint);

        bodyPath.reset();
        bodyPath.addRoundRect(bodyRect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(bodyPath);

        // sorot tombol
        glowPaint.setColor(0x663D8BFF);
        if (leftGlow) {
            canvas.drawRect(bodyRect.left, bodyRect.top, cx, bodyRect.top + bodyH * 0.44f, glowPaint);
        }
        if (rightGlow) {
            canvas.drawRect(cx, bodyRect.top, bodyRect.right, bodyRect.top + bodyH * 0.44f, glowPaint);
        }
        if (middleGlow) {
            canvas.drawRect(cx - bodyW * 0.18f, bodyRect.top,
                    cx + bodyW * 0.18f, bodyRect.top + bodyH * 0.44f, glowPaint);
        }

        // garis pemisah tombol
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(1.4f));
        strokePaint.setColor(0x38000000);
        canvas.drawLine(cx, bodyRect.top, cx, bodyRect.top + bodyH * 0.32f, strokePaint);
        canvas.drawLine(bodyRect.left, bodyRect.top + bodyH * 0.32f,
                bodyRect.right, bodyRect.top + bodyH * 0.32f, strokePaint);

        // roda gulir
        accentPaint.setColor(0xFF2F7BFF);
        RectF wheel = new RectF(cx - bodyW * 0.075f, bodyRect.top + bodyH * 0.10f,
                cx + bodyW * 0.075f, bodyRect.top + bodyH * 0.25f);
        canvas.drawRoundRect(wheel, bodyW * 0.08f, bodyW * 0.08f, accentPaint);
        canvas.restore();

        // tepi badan
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(0x59FFFFFF);
        canvas.drawRoundRect(bodyRect, radius, radius, strokePaint);

        // titik sentuh
        if (touching) {
            dotPaint.setColor(0x332F7BFF);
            canvas.drawCircle(touchX, touchY, dp(40), dotPaint);
            dotPaint.setColor(0x662F7BFF);
            canvas.drawCircle(touchX, touchY, dp(22), dotPaint);
            dotPaint.setColor(0xE6FFFFFF);
            canvas.drawCircle(touchX, touchY, dp(7), dotPaint);
        }

        // petunjuk
        hintPaint.setColor(0xFF7E8DA1);
        hintPaint.setTextSize(dp(11.5f));
        canvas.drawText("Geser = gerak   •   Ketuk = klik kiri   •   Tahan = drag",
                cx, h - dp(26), hintPaint);
        canvas.drawText("2 jari = gulir   •   2 jari ketuk = klik kanan   •   3 jari = tengah",
                cx, h - dp(10), hintPaint);
    }
}
