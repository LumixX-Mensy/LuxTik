/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * LuxTik: a small streak pet beside the days: a flame with a face, arms and legs, in the color its
 * pet has got to. Drawn here, since TikTok's own is an animation it downloads for each chat.
 */
public final class StreakPetView extends View {
    /** From the first color to the last: the top of the flame, then its foot. */
    private static final int[][] COLORS = {{0xFFFF8A00, 0xFFFFD54A}, {0xFFFF4D2E, 0xFFFFA24A}, {0xFFFF3D6E, 0xFFFF9BA8},
            {0xFFE62BD0, 0xFFFF9CEB}, {0xFF7B4DFF, 0xFFC9B0FF}, {0xFF1F6BFF, 0xFF4FC8FF}};
    /** The days TikTok gives a new badge at. */
    private static final int[] BADGES = {10, 30, 100, 200, 400};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int look;

    public StreakPetView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** {@code level} is the pet's own, or 0 without one, when the days pick the color. */
    public void grown(int level, int days) {
        look = look(level, days);
        invalidate();
    }

    static int look(int level, int days) {
        if (level > 0) return Math.min(level, COLORS.length) - 1;
        int look = 0;
        while (look < BADGES.length && days >= BADGES[look]) look++;
        return look;
    }

    /** The top color of the flame for this level: the day count is drawn in it, so the color tells the level. */
    public static int topColor(int level, int days) {
        return COLORS[look(level, days)][0];
    }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(size / 100f, size / 100f);
        int top = COLORS[look][0];
        int foot = COLORS[look][1];

        // Arms and legs, behind the body.
        paint.setShader(null);
        paint.setColor(top);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(6);
        path.reset();
        path.moveTo(24, 56);
        path.quadTo(10, 64, 13, 76);
        path.moveTo(76, 56);
        path.quadTo(90, 64, 87, 76);
        path.moveTo(41, 82);
        path.lineTo(40, 94);
        path.lineTo(33, 95);
        path.moveTo(59, 82);
        path.lineTo(60, 94);
        path.lineTo(67, 95);
        canvas.drawPath(path, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 4, 0, 86, top, foot, Shader.TileMode.CLAMP));
        path.reset();
        path.moveTo(53, 3);
        path.cubicTo(55, 14, 67, 17, 68, 32);
        path.cubicTo(73, 29, 74, 23, 74, 18);
        path.cubicTo(84, 28, 80, 40, 80, 54);
        path.cubicTo(80, 76, 70, 86, 50, 86);
        path.cubicTo(30, 86, 20, 76, 20, 54);
        path.cubicTo(20, 42, 15, 32, 25, 21);
        path.cubicTo(25, 28, 28, 31, 32, 31);
        path.cubicTo(33, 16, 49, 16, 53, 3);
        path.close();
        canvas.drawPath(path, paint);
        paint.setShader(null);

        // The face: big eyes, brows and a crooked smile.
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(40, 50, 9.5f, paint);
        canvas.drawCircle(60, 50, 9.5f, paint);
        paint.setColor(0xFF1B1530);
        canvas.drawCircle(42, 51, 4.8f, paint);
        canvas.drawCircle(62, 51, 4.8f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.6f);
        canvas.drawArc(new RectF(38, 52, 64, 74), 25, 115, false, paint);
        canvas.drawLine(33, 38, 43, 35.5f, paint);
        canvas.drawLine(58, 35.5f, 68, 38, paint);
        canvas.restore();
    }
}
