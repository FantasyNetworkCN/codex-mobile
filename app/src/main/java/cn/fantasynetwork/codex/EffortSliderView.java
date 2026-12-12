package cn.fantasynetwork.codex;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

public final class EffortSliderView extends View {
    public interface Listener {
        void onLevelChanged(int level);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] stops = positionsForCount(3);
    private int level = 2;
    private float displayProgress = stops[level];
    private float thumbScale = 1f;
    private float burstProgress = 1f;
    private Listener listener;
    private ValueAnimator positionAnimator;
    private ValueAnimator scaleAnimator;
    private ValueAnimator burstAnimator;

    public EffortSliderView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(true);
        setFocusable(true);
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    void setLevel(int level) {
        int next = Math.max(0, Math.min(stops.length - 1, level));
        boolean changed = next != this.level;
        this.level = next;
        float target = stops[next];
        if (changed) {
            animateTo(target);
            animateThumb();
            if (next == stops.length - 1) {
                startBurst();
            }
        } else {
            displayProgress = target;
            invalidate();
        }
    }

    void setLevelCount(int count) {
        int safeCount = Math.max(2, Math.min(6, count));
        if (stops.length != safeCount) {
            stops = positionsForCount(safeCount);
            level = Math.min(level, stops.length - 1);
            displayProgress = stops[level];
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        float horizontalPadding = 10f * density;
        float trackHeight = 14f * density;
        float centerY = getHeight() / 2f;
        float left = horizontalPadding;
        float right = getWidth() - horizontalPadding;
        float trackTop = centerY - trackHeight / 2f;
        float radius = trackHeight / 2f;
        float thumbX = left + (right - left) * displayProgress;

        paint.setColor(getContext().getColor(R.color.codex_border));
        canvas.drawRoundRect(left, trackTop, right, trackTop + trackHeight, radius, radius, paint);

        paint.setColor(getContext().getColor(R.color.codex_model_picker_blue));
        canvas.drawRoundRect(left, trackTop, thumbX, trackTop + trackHeight, radius, radius, paint);

        paint.setColor(0x99FFFFFF);
        for (float stop : stops) {
            canvas.drawCircle(
                    left + (right - left) * stop,
                    centerY,
                    2.2f * density,
                    paint
            );
        }

        if (burstProgress < 1f) {
            drawBurst(canvas, thumbX, centerY, density);
        }

        if (level == stops.length - 1) {
            paint.setColor(0x330A84FF);
            canvas.drawCircle(thumbX, centerY, 18f * density, paint);
        }
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(thumbX, centerY, 13f * density * thumbScale, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() != MotionEvent.ACTION_DOWN
                && event.getAction() != MotionEvent.ACTION_MOVE
                && event.getAction() != MotionEvent.ACTION_UP) {
            return false;
        }
        float density = getResources().getDisplayMetrics().density;
        float horizontalPadding = 10f * density;
        float progress = (event.getX() - horizontalPadding)
                / Math.max(1f, getWidth() - horizontalPadding * 2f);
        int nearest = 0;
        float nearestDistance = Float.MAX_VALUE;
        for (int index = 0; index < stops.length; index++) {
            float distance = Math.abs(progress - stops[index]);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = index;
            }
        }
        if (nearest != level) {
            level = nearest;
            animateTo(stops[nearest]);
            animateThumb();
            if (nearest == stops.length - 1) {
                startBurst();
            }
            if (listener != null) {
                listener.onLevelChanged(level);
            }
        }
        if (event.getAction() == MotionEvent.ACTION_UP) {
            performClick();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator(positionAnimator);
        cancelAnimator(scaleAnimator);
        cancelAnimator(burstAnimator);
        super.onDetachedFromWindow();
    }

    private void animateTo(float target) {
        cancelAnimator(positionAnimator);
        positionAnimator = ValueAnimator.ofFloat(displayProgress, target);
        positionAnimator.setDuration(180L);
        positionAnimator.setInterpolator(new DecelerateInterpolator());
        positionAnimator.addUpdateListener(animation -> {
            displayProgress = (float) animation.getAnimatedValue();
            invalidate();
        });
        positionAnimator.start();
    }

    private void animateThumb() {
        cancelAnimator(scaleAnimator);
        scaleAnimator = ValueAnimator.ofFloat(1f, 1.18f, 1f);
        scaleAnimator.setDuration(260L);
        scaleAnimator.setInterpolator(new DecelerateInterpolator());
        scaleAnimator.addUpdateListener(animation -> {
            thumbScale = (float) animation.getAnimatedValue();
            invalidate();
        });
        scaleAnimator.start();
    }

    private void startBurst() {
        cancelAnimator(burstAnimator);
        burstAnimator = ValueAnimator.ofFloat(0f, 1f);
        burstAnimator.setDuration(520L);
        burstAnimator.setInterpolator(new DecelerateInterpolator());
        burstAnimator.addUpdateListener(animation -> {
            burstProgress = (float) animation.getAnimatedValue();
            invalidate();
        });
        burstAnimator.start();
    }

    private void drawBurst(Canvas canvas, float centerX, float centerY, float density) {
        int count = 12;
        for (int index = 0; index < count; index++) {
            double angle = (Math.PI * 2d * index) / count;
            float distance = (8f + 20f * burstProgress) * density;
            float x = centerX + (float) Math.cos(angle) * distance;
            float y = centerY + (float) Math.sin(angle) * distance;
            int alpha = Math.max(0, Math.round(220f * (1f - burstProgress)));
            paint.setColor((alpha << 24) | 0x0A84FF);
            canvas.drawCircle(x, y, (1.8f - burstProgress) * density, paint);
        }
    }

    private static void cancelAnimator(ValueAnimator animator) {
        if (animator != null) {
            animator.cancel();
        }
    }

    private static float[] positionsForCount(int count) {
        if (count == 2) {
            return new float[]{0.1f, 0.9f};
        }
        if (count == 3) {
            return new float[]{0.1f, 0.5f, 0.9f};
        }
        if (count == 4) {
            return new float[]{0.07f, 0.35f, 0.63f, 0.93f};
        }
        if (count == 5) {
            return new float[]{0.07f, 0.285f, 0.5f, 0.715f, 0.93f};
        }
        return new float[]{0.06f, 0.236f, 0.412f, 0.588f, 0.764f, 0.94f};
    }
}
