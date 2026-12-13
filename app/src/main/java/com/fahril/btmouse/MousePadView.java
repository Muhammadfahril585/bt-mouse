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
 *  - 1 jari geser             = gerakkan kursor
 *  - 1 jari ketuk             = klik kiri (dua kali cepat = klik ganda)
 *  - 1 jari tahan 0,45 dtk    = drag (tombol kiri terkunci, ketuk lagi untuk lepas)
 *  - roda gulir diusap        = gulir cepat + lanjut sendiri (momentum)
 *  - roda gulir ketuk atas/bawah = gulir satu langkah
 *  - roda gulir tahan         = gulir berulang
 *  - 2 jari geser             = gulir (cadangan) + horizontal
 *  - 2 jari ketuk             = klik kanan
 *  - 3 jari ketuk             = klik tengah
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

    private static final int MODE_NONE = 0;
    private static final int MODE_MOVE = 1;
    private static final int MODE_SCROLL = 2;
    private static final int MODE_WHEEL = 3;

    private static final long LONG_PRESS_MS = 450;
    private static final long TAP_MAX_MS = 380;
    private static final long WHEEL_REPEAT_DELAY = 380;
    private static final long WHEEL_REPEAT_EVERY = 80;
    private static final float WHEEL_FRICTION = 0.88f;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final float density;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chevronPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bodyPath = new Path();
    private final Path chevronPath = new Path();
    private final RectF bodyRect = new RectF();
    private final RectF wheelRect = new RectF();
    private final RectF wheelTouch = new RectF();

    private Listener listener;
    private float speed = 1.5f;

    private int mode = MODE_NONE;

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

    // roda gulir
    private boolean wheelActive;
    private boolean wheelMoved;
    private boolean wheelRepeating;
    private long wheelDownAt;
    private long wheelMoveAt;
    private float wheelLastY;
    private float wheelAcc;
    private float wheelVel;
    private float momentum;
    private boolean momentumRunning;
    private boolean geometryReady;

    public MousePadView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setFocusable(true);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        chevronPaint.setStyle(Paint.Style.FILL);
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

    // ------------------------------------------------------------- tata letak

    private void layoutGeometry() {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float bodyH = Math.min(h * 0.62f, w * 1.15f);
        float bodyW = bodyH * 0.60f;
        float cx = w / 2f;
        float cy = h * 0.44f;
        bodyRect.set(cx - bodyW / 2f, cy - bodyH / 2f, cx + bodyW / 2f, cy + bodyH / 2f);

        float wheelW = bodyW * 0.20f;
        float wheelH = bodyH * 0.18f;
        wheelRect.set(cx - wheelW / 2f, bodyRect.top + bodyH * 0.085f,
                cx + wheelW / 2f, bodyRect.top + bodyH * 0.085f + wheelH);

        // area sentuh roda diperbesar supaya gampang kena jempol
        float growX = Math.max(0f, (dp(56) - wheelRect.width()) / 2f);
        float growY = Math.max(0f, (dp(76) - wheelRect.height()) / 2f);
        wheelTouch.set(wheelRect.left - growX, wheelRect.top - growY,
                wheelRect.right + growX, wheelRect.bottom + growY);
        geometryReady = true;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutGeometry();
    }

    // ------------------------------------------------------------ roda gulir

    private int wheelDirection() {
        return touchY < wheelRect.centerY() ? 1 : -1;
    }

    private void emitWheelSteps() {
        if (listener == null) {
            return;
        }
        float step = dp(13);
        int guard = 0;
        while (Math.abs(wheelAcc) >= step && guard++ < 6) {
            int dir = wheelAcc > 0 ? 1 : -1;
            // jari turun = halaman turun = roda negatif
            listener.onScroll(-dir, 0);
            wheelAcc -= dir * step;
        }
    }

    private final Runnable wheelRepeat = new Runnable() {
        @Override
        public void run() {
            if (mode != MODE_WHEEL || wheelMoved || listener == null) {
                return;
            }
            wheelRepeating = true;
            listener.onScroll(wheelDirection(), 0);
            invalidate();
            ui.postDelayed(this, WHEEL_REPEAT_EVERY);
        }
    };

    private final Runnable momentumStep = new Runnable() {
        @Override
        public void run() {
            if (Math.abs(momentum) < 0.3f) {
                momentum = 0;
                momentumRunning = false;
                return;
            }
            wheelAcc += momentum;
            emitWheelSteps();
            momentum *= WHEEL_FRICTION;
            ui.postDelayed(this, 16);
        }
    };

    private void startMomentum() {
        if (!momentumRunning && Math.abs(momentum) > 0.3f) {
            momentumRunning = true;
            ui.postDelayed(momentumStep, 16);
        }
    }

    private void stopMomentum() {
        momentum = 0;
        momentumRunning = false;
        ui.removeCallbacks(momentumStep);
    }

    private void endWheel() {
        ui.removeCallbacks(wheelRepeat);
        wheelActive = false;
        wheelRepeating = false;
        wheelMoved = false;
        wheelVel = 0;
        if (mode == MODE_WHEEL) {
            mode = MODE_NONE;
        }
        invalidate();
    }

    // ------------------------------------------------------------- sentuhan

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (moved || !touching || listener == null || mode != MODE_MOVE) {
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
        if (!geometryReady) {
            layoutGeometry();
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
                stopMomentum();

                if (geometryReady && wheelTouch.contains(touchX, touchY)) {
                    mode = MODE_WHEEL;
                    wheelActive = true;
                    wheelMoved = false;
                    wheelRepeating = false;
                    wheelDownAt = event.getEventTime();
                    wheelMoveAt = event.getEventTime();
                    wheelLastY = touchY;
                    wheelAcc = 0;
                    wheelVel = 0;
                    ui.postDelayed(wheelRepeat, WHEEL_REPEAT_DELAY);
                } else {
                    mode = MODE_MOVE;
                    ui.postDelayed(longPress, LONG_PRESS_MS);
                }
                invalidate();
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                maxPointers = Math.max(maxPointers, event.getPointerCount());
                moved = true;
                ui.removeCallbacks(longPress);
                endWheel();
                mode = MODE_SCROLL;
                scrollBaseValid = false;
                scrollAccX = 0;
                scrollAccY = 0;
                touchX = event.getX();
                touchY = event.getY();
                invalidate();
                return true;

            case MotionEvent.ACTION_POINTER_UP: {
                if (event.getPointerCount() - 1 <= 0) {
                    return true;
                }
                int index = event.getActionIndex() == 0 ? 1 : 0;
                mode = MODE_MOVE;
                moved = true;
                lastX = event.getX(index);
                lastY = event.getY(index);
                touchX = lastX;
                touchY = lastY;
                scrollBaseValid = false;
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_MOVE:
                touchX = event.getX();
                touchY = event.getY();

                if (mode == MODE_WHEEL) {
                    float dy = event.getY() - wheelLastY;
                    wheelLastY = event.getY();
                    long now = event.getEventTime();
                    long dt = Math.max(1, now - wheelMoveAt);
                    wheelMoveAt = now;
                    wheelVel = 0.65f * wheelVel + 0.35f * (dy / dt);
                    if (!wheelMoved && Math.abs(event.getY() - downY) > dp(4)) {
                        wheelMoved = true;
                        ui.removeCallbacks(wheelRepeat);
                    }
                    wheelAcc += dy;
                    emitWheelSteps();
                    invalidate();
                    return true;
                }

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

                if (mode == MODE_WHEEL) {
                    ui.removeCallbacks(wheelRepeat);
                    long duration = event.getEventTime() - wheelDownAt;
                    if (!wheelMoved && !wheelRepeating && duration < TAP_MAX_MS) {
                        // ketuk = satu langkah
                        listener.onScroll(wheelDirection(), 0);
                    } else if (wheelMoved && Math.abs(wheelVel) > 0.04f) {
                        momentum = clampF(wheelVel * 16f, -48f, 48f);
                        startMomentum();
                    }
                    endWheel();
                    moved = false;
                    return true;
                }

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
                mode = MODE_NONE;
                invalidate();
                return true;

            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(longPress);
                touching = false;
                moved = false;
                endWheel();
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
        float step = dp(20);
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

    private static float clampF(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    // --------------------------------------------------------------- gambar

    @Override
    protected void onDraw(Canvas canvas) {
        layoutGeometry();
        float w = getWidth();
        float h = getHeight();

        bgPaint.setShader(new LinearGradient(0, 0, 0, h,
                0xFF0E1116, 0xFF171E28, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, bgPaint);

        float bodyH = bodyRect.height();
        float bodyW = bodyRect.width();
        float radius = bodyW / 2f;
        float cx = bodyRect.centerX();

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

        // ---- roda gulir
        accentPaint.setShader(null);
        accentPaint.setColor(wheelActive ? 0xFF1B5FE0 : 0xFF2F7BFF);
        canvas.drawRoundRect(wheelRect, wheelRect.width() / 2f, wheelRect.width() / 2f, accentPaint);

        // cincin saat disentuh
        if (wheelActive) {
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(dp(2.5f));
            strokePaint.setColor(0x8848A0FF);
            canvas.drawRoundRect(wheelRect, wheelRect.width() / 2f, wheelRect.width() / 2f, strokePaint);
        }

        // panah atas / bawah di roda
        chevronPaint.setColor(0xFFFFFFFF);
        float cw = wheelRect.width() * 0.30f;
        float chh = wheelRect.width() * 0.22f;
        float upY = wheelRect.top + wheelRect.height() * 0.30f;
        float downY = wheelRect.top + wheelRect.height() * 0.70f;
        chevronPath.reset();
        chevronPath.moveTo(wheelRect.centerX() - cw, upY + chh / 2f);
        chevronPath.lineTo(wheelRect.centerX(), upY - chh / 2f);
        chevronPath.lineTo(wheelRect.centerX() + cw, upY + chh / 2f);
        chevronPath.close();
        canvas.drawPath(chevronPath, chevronPaint);

        chevronPath.reset();
        chevronPath.moveTo(wheelRect.centerX() - cw, downY - chh / 2f);
        chevronPath.lineTo(wheelRect.centerX(), downY + chh / 2f);
        chevronPath.lineTo(wheelRect.centerX() + cw, downY - chh / 2f);
        chevronPath.close();
        canvas.drawPath(chevronPath, chevronPaint);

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
            canvas.drawCircle(touchX, touchY, dp(5), dotPaint);
        }

        // petunjuk
        hintPaint.setColor(0xFF7E8DA1);
        hintPaint.setTextSize(dp(11.5f));
        canvas.drawText("Geser = gerak   •   Ketuk = klik kiri   •   Tahan = drag",
                cx, h - dp(26), hintPaint);
        canvas.drawText("Roda gulir: usap naik/turun, atau ketuk panahnya",
                cx, h - dp(10), hintPaint);
    }
}
