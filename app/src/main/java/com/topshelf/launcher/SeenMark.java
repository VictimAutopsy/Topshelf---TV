package com.topshelf.launcher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * The check mark on a title you've finished (1.0.606, Chad said yes to it): a movie you've watched, or a show with every
 * episode out so far watched (Progress.finished). The same round mark episodes carry on a show's page. On a poster it sits
 * on the right edge just under the top: poster art from a poster service has its badges along the top and the rating along
 * the foot, and that spot is free on both. On a wide picture (its logo is at the bottom left) it's in the top right corner.
 */
final class SeenMark {
    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path T = new Path();
    /** l, t, r, b: the card; R: a rem in pixels (main thread) */
    static void draw(Canvas c, float l, float t, float r, float b, float R) {
        float rad = 1.05f * R, x = r - .6f * R - rad, y = t + (b - t > r - l ? (b - t) * .13f : .6f * R) + rad;
        boolean nn = GlassPanel.neon();
        P.setStyle(Paint.Style.FILL);
        P.setColor(0x99000000); c.drawCircle(x, y, rad + .18f * R, P);          // (a dark edge: it reads on a bright picture too)
        P.setColor(nn ? GlassPanel.NEON_CYAN : 0xFF30D158); c.drawCircle(x, y, rad, P);
        T.rewind(); T.moveTo(x - .46f * R, y + .02f * R); T.lineTo(x - .12f * R, y + .36f * R); T.lineTo(x + .48f * R, y - .34f * R);
        P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(.27f * R); P.setStrokeCap(Paint.Cap.ROUND); P.setStrokeJoin(Paint.Join.ROUND);
        P.setColor(nn ? GlassPanel.NEON_VOID : 0xFFFFFFFF);
        c.drawPath(T, P);
        P.setStyle(Paint.Style.FILL);
    }
}
