package me.botswork.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/**
 * Native UI palette + self-drawn vector icons (no emoji UI icons,
 * per standing rule). Colours follow the system theme and match
 * botswork.me: dark bg #1C1C1C, light bg #F3F3F3.
 */
public final class Ui {
    public final boolean dark;
    public final int bg, card, fg, sub, hint, border, accent, onAccent, bubble, bubbleFg, danger, chip;

    private Ui(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg = 0xFF0E0E0E; card = 0xFF1B1B1B; fg = 0xFFF0F0F0; sub = 0xFFA8A8A8;
            hint = 0xFF5E5E5E; border = 0xFF2A2A2A; accent = 0xFFEFEFEF; onAccent = 0xFF101010;
            bubble = 0xFFEFEFEF; bubbleFg = 0xFF101010; danger = 0xFFFF7A6B; chip = 0xFF1E1E1E;
        } else {
            bg = 0xFFF3F3F3; card = 0xFFFFFFFF; fg = 0xFF181818; sub = 0xFF676767;
            hint = 0xFF9B9B9B; border = 0xFFDCDCDC; accent = 0xFF1C1C1C; onAccent = 0xFFFFFFFF;
            bubble = 0xFF1C1C1C; bubbleFg = 0xFFFFFFFF; danger = 0xFFC22E1F; chip = 0xFFE7E7E7;
        }
    }

    public static Ui of(Context ctx) {
        boolean dark = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return new Ui(dark);
    }

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    /** Web bubble corners: outer 24, small corner 14 (tl,tr,br,bl). */
    public GradientDrawable corners(int fill, int stroke, Context ctx,
                                    float tl, float tr, float br, float bl) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadii(new float[]{dp(ctx,tl),dp(ctx,tl),dp(ctx,tr),dp(ctx,tr),
                dp(ctx,br),dp(ctx,br),dp(ctx,bl),dp(ctx,bl)});
        if (stroke != 0) d.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        return d;
    }

    public GradientDrawable box(int fill, int stroke, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        return d;
    }

    /** Icon kinds drawn with strokes on a 24-unit grid. */
    public static final int ICON_CHAT = 1, ICON_SHOP = 2, ICON_USER = 3, ICON_PLUS = 4,
            ICON_BACK = 5, ICON_SEND = 6, ICON_ATTACH = 7, ICON_GLOBE = 8, ICON_PROXY = 9,
            ICON_LOGOUT = 10, ICON_CHEVRON = 11, ICON_STOP = 12, ICON_REFRESH = 13,
            ICON_CLOSE = 14, ICON_EXTERNAL = 15, ICON_ACCOUNT = 16, ICON_INFO = 17, ICON_SEARCH = 18, ICON_PIN = 19,
            ICON_MENU = 20, ICON_MIC = 21, ICON_EDIT = 22, ICON_SETTINGS = 23,
            ICON_MORE = 24, ICON_CAMERA = 25, ICON_DOWNLOAD = 26,
            ICON_QR = 27, ICON_FINGERPRINT = 28, ICON_MAIL = 29;

    public static final class IconView extends View {
        private final int kind;
        private int color;
        private float glyphDp = 20f;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public IconView(Context ctx, int kind, int color) {
            super(ctx);
            this.kind = kind;
            this.color = color;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        /** Glyph size in dp, independent of the (larger) touch target.
         *  Web reference: 38px icon buttons carry 18-20px svg glyphs;
         *  drawing the glyph at touch-target size was the 2.0.2
         *  "giant crude icons" bug. */
        public IconView glyph(float dp) { glyphDp = dp; invalidate(); return this; }

        public void setColor(int c) { color = c; invalidate(); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float glyph = Math.min(Math.min(w, h),
                    glyphDp * getResources().getDisplayMetrics().density);
            float s = glyph / 24f;
            float ox = (w - 24f * s) / 2f, oy = (h - 24f * s) / 2f;
            paint.setColor(color);
            paint.setStrokeWidth(1.9f * s);
            Path p = new Path();
            switch (kind) {
                case ICON_CHAT:
                    p.moveTo(ox + 4 * s, oy + 5 * s);
                    p.lineTo(ox + 20 * s, oy + 5 * s);
                    p.lineTo(ox + 20 * s, oy + 16 * s);
                    p.lineTo(ox + 10 * s, oy + 16 * s);
                    p.lineTo(ox + 5.5f * s, oy + 20 * s);
                    p.lineTo(ox + 5.5f * s, oy + 16 * s);
                    p.lineTo(ox + 4 * s, oy + 16 * s);
                    p.close();
                    canvas.drawPath(p, paint);
                    line(canvas, ox, oy, s, 8, 9.5f, 16, 9.5f);
                    line(canvas, ox, oy, s, 8, 13, 13, 13);
                    break;
                case ICON_SHOP:
                    p.moveTo(ox + 5 * s, oy + 8 * s);
                    p.lineTo(ox + 6.5f * s, oy + 4 * s);
                    p.lineTo(ox + 17.5f * s, oy + 4 * s);
                    p.lineTo(ox + 19 * s, oy + 8 * s);
                    canvas.drawPath(p, paint);
                    canvas.drawArc(new RectF(ox + 5 * s, oy + 8 * s, ox + 12 * s, oy + 13 * s), 0, 180, false, paint);
                    canvas.drawArc(new RectF(ox + 12 * s, oy + 8 * s, ox + 19 * s, oy + 13 * s), 0, 180, false, paint);
                    p.reset();
                    p.moveTo(ox + 6 * s, oy + 11.5f * s);
                    p.lineTo(ox + 6 * s, oy + 20 * s);
                    p.lineTo(ox + 18 * s, oy + 20 * s);
                    p.lineTo(ox + 18 * s, oy + 11.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_USER:
                    canvas.drawCircle(ox + 12 * s, oy + 8.5f * s, 3.8f * s, paint);
                    p.moveTo(ox + 5 * s, oy + 20 * s);
                    p.cubicTo(ox + 5 * s, oy + 15.5f * s, ox + 8.5f * s, oy + 14 * s, ox + 12 * s, oy + 14 * s);
                    p.cubicTo(ox + 15.5f * s, oy + 14 * s, ox + 19 * s, oy + 15.5f * s, ox + 19 * s, oy + 20 * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_PLUS:
                    line(canvas, ox, oy, s, 12, 5, 12, 19);
                    line(canvas, ox, oy, s, 5, 12, 19, 12);
                    break;
                case ICON_BACK:
                    p.moveTo(ox + 15 * s, oy + 4.5f * s);
                    p.lineTo(ox + 8 * s, oy + 12 * s);
                    p.lineTo(ox + 15 * s, oy + 19.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_CHEVRON:
                    p.moveTo(ox + 9 * s, oy + 4.5f * s);
                    p.lineTo(ox + 16 * s, oy + 12 * s);
                    p.lineTo(ox + 9 * s, oy + 19.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_SEND:
                    p.moveTo(ox + 4 * s, oy + 12 * s);
                    p.lineTo(ox + 20 * s, oy + 4.5f * s);
                    p.lineTo(ox + 14.5f * s, oy + 20 * s);
                    p.lineTo(ox + 11 * s, oy + 13.5f * s);
                    p.close();
                    canvas.drawPath(p, paint);
                    line(canvas, ox, oy, s, 11, 13.5f, 20, 4.5f);
                    break;
                case ICON_ATTACH:
                    p.moveTo(ox + 20 * s, oy + 12.5f * s);
                    p.lineTo(ox + 11.5f * s, oy + 20.5f * s);
                    p.cubicTo(ox + 9.5f * s, oy + 22.5f * s, ox + 6.5f * s, oy + 19.5f * s, ox + 8.5f * s, oy + 17.5f * s);
                    p.lineTo(ox + 16.5f * s, oy + 9.5f * s);
                    p.cubicTo(ox + 18 * s, oy + 8 * s, ox + 20.5f * s, oy + 10.5f * s, ox + 19 * s, oy + 12 * s);
                    p.lineTo(ox + 11.5f * s, oy + 19.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_GLOBE:
                    canvas.drawCircle(ox + 12 * s, oy + 12 * s, 8.5f * s, paint);
                    line(canvas, ox, oy, s, 3.5f, 12, 20.5f, 12);
                    canvas.drawArc(new RectF(ox + 8 * s, oy + 3.5f * s, ox + 16 * s, oy + 20.5f * s), 90, 180, false, paint);
                    canvas.drawArc(new RectF(ox + 8 * s, oy + 3.5f * s, ox + 16 * s, oy + 20.5f * s), 270, 180, false, paint);
                    break;
                case ICON_PROXY:
                    p.moveTo(ox + 12 * s, oy + 3.5f * s);
                    p.lineTo(ox + 19 * s, oy + 6 * s);
                    p.lineTo(ox + 19 * s, oy + 12 * s);
                    p.cubicTo(ox + 19 * s, oy + 16.5f * s, ox + 16 * s, oy + 19.5f * s, ox + 12 * s, oy + 20.5f * s);
                    p.cubicTo(ox + 8 * s, oy + 19.5f * s, ox + 5 * s, oy + 16.5f * s, ox + 5 * s, oy + 12 * s);
                    p.lineTo(ox + 5 * s, oy + 6 * s);
                    p.close();
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(ox + 9 * s, oy + 12 * s);
                    p.lineTo(ox + 11.2f * s, oy + 14.2f * s);
                    p.lineTo(ox + 15.5f * s, oy + 9.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_LOGOUT:
                    p.moveTo(ox + 10 * s, oy + 4 * s);
                    p.lineTo(ox + 5 * s, oy + 4 * s);
                    p.lineTo(ox + 5 * s, oy + 20 * s);
                    p.lineTo(ox + 10 * s, oy + 20 * s);
                    canvas.drawPath(p, paint);
                    line(canvas, ox, oy, s, 10, 12, 20, 12);
                    p.reset();
                    p.moveTo(ox + 16 * s, oy + 7.5f * s);
                    p.lineTo(ox + 20.5f * s, oy + 12 * s);
                    p.lineTo(ox + 16 * s, oy + 16.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_STOP:
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRoundRect(new RectF(ox + 7 * s, oy + 7 * s, ox + 17 * s, oy + 17 * s),
                            2 * s, 2 * s, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case ICON_REFRESH:
                    canvas.drawArc(new RectF(ox + 5 * s, oy + 5 * s, ox + 19 * s, oy + 19 * s),
                            -40, 290, false, paint);
                    p.moveTo(ox + 19.5f * s, oy + 4.5f * s);
                    p.lineTo(ox + 19.2f * s, oy + 9.5f * s);
                    p.lineTo(ox + 14.5f * s, oy + 8.8f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_CLOSE:
                    line(canvas, ox, oy, s, 6, 6, 18, 18);
                    line(canvas, ox, oy, s, 18, 6, 6, 18);
                    break;
                case ICON_EXTERNAL:
                    p.moveTo(ox + 14 * s, oy + 4 * s);
                    p.lineTo(ox + 20 * s, oy + 4 * s);
                    p.lineTo(ox + 20 * s, oy + 10 * s);
                    canvas.drawPath(p, paint);
                    line(canvas, ox, oy, s, 20, 4, 11, 13);
                    p.reset();
                    p.moveTo(ox + 18 * s, oy + 14 * s);
                    p.lineTo(ox + 18 * s, oy + 20 * s);
                    p.lineTo(ox + 4 * s, oy + 20 * s);
                    p.lineTo(ox + 4 * s, oy + 6 * s);
                    p.lineTo(ox + 10 * s, oy + 6 * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_ACCOUNT:
                    canvas.drawRoundRect(new RectF(ox + 4 * s, oy + 6 * s, ox + 20 * s, oy + 18 * s),
                            2 * s, 2 * s, paint);
                    line(canvas, ox, oy, s, 4, 10, 20, 10);
                    line(canvas, ox, oy, s, 7, 14.5f, 11, 14.5f);
                    break;
                case ICON_INFO:
                    canvas.drawCircle(ox + 12 * s, oy + 12 * s, 8.5f * s, paint);
                    line(canvas, ox, oy, s, 12, 11, 12, 16.5f);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(ox + 12 * s, oy + 7.8f * s, 1.1f * s, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case ICON_SEARCH:
                    canvas.drawCircle(ox + 11 * s, oy + 11 * s, 6.5f * s, paint);
                    line(canvas, ox, oy, s, 15.8f, 15.8f, 20.5f, 20.5f);
                    break;
                case ICON_PIN:
                    p.moveTo(ox + 9 * s, oy + 4 * s);
                    p.lineTo(ox + 15 * s, oy + 4 * s);
                    p.lineTo(ox + 14 * s, oy + 10 * s);
                    p.lineTo(ox + 18 * s, oy + 14 * s);
                    p.lineTo(ox + 13 * s, oy + 14 * s);
                    p.lineTo(ox + 13 * s, oy + 20 * s);
                    p.lineTo(ox + 11 * s, oy + 20 * s);
                    p.lineTo(ox + 11 * s, oy + 14 * s);
                    p.lineTo(ox + 6 * s, oy + 14 * s);
                    p.lineTo(ox + 10 * s, oy + 10 * s);
                    p.close();
                    canvas.drawPath(p, paint);
                    break;
                case ICON_MENU:
                    line(canvas, ox, oy, s, 4, 6, 20, 6);
                    line(canvas, ox, oy, s, 4, 12, 20, 12);
                    line(canvas, ox, oy, s, 4, 18, 20, 18);
                    break;
                case ICON_MORE:
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(ox + 12 * s, oy + 5.5f * s, 1.6f * s, paint);
                    canvas.drawCircle(ox + 12 * s, oy + 12 * s, 1.6f * s, paint);
                    canvas.drawCircle(ox + 12 * s, oy + 18.5f * s, 1.6f * s, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case ICON_CAMERA:
                    p.moveTo(ox + 3 * s, oy + 8 * s);
                    p.lineTo(ox + 7 * s, oy + 8 * s);
                    p.lineTo(ox + 9 * s, oy + 5 * s);
                    p.lineTo(ox + 15 * s, oy + 5 * s);
                    p.lineTo(ox + 17 * s, oy + 8 * s);
                    p.lineTo(ox + 21 * s, oy + 8 * s);
                    p.lineTo(ox + 21 * s, oy + 19 * s);
                    p.lineTo(ox + 3 * s, oy + 19 * s);
                    p.close();
                    canvas.drawPath(p, paint);
                    canvas.drawCircle(ox + 12 * s, oy + 13.5f * s, 3.5f * s, paint);
                    break;
                case ICON_DOWNLOAD:
                    line(canvas, ox, oy, s, 12, 4, 12, 15);
                    p.moveTo(ox + 6.5f * s, oy + 10.5f * s);
                    p.lineTo(ox + 12 * s, oy + 16 * s);
                    p.lineTo(ox + 17.5f * s, oy + 10.5f * s);
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(ox + 5 * s, oy + 17.5f * s);
                    p.lineTo(ox + 5 * s, oy + 20 * s);
                    p.lineTo(ox + 19 * s, oy + 20 * s);
                    p.lineTo(ox + 19 * s, oy + 17.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                case ICON_MIC:
                    canvas.drawRoundRect(new RectF(ox + 9 * s, oy + 3 * s, ox + 15 * s, oy + 14 * s), 3 * s, 3 * s, paint);
                    canvas.drawArc(new RectF(ox + 6 * s, oy + 8 * s, ox + 18 * s, oy + 19 * s), 0, 180, false, paint);
                    line(canvas, ox, oy, s, 12, 19, 12, 21.5f);
                    line(canvas, ox, oy, s, 8.5f, 21.5f, 15.5f, 21.5f);
                    break;
                case ICON_EDIT:
                    // Square-pen (new chat): open square + diagonal pen.
                    p.moveTo(ox + 12 * s, oy + 20 * s);
                    p.lineTo(ox + 5 * s, oy + 20 * s);
                    p.lineTo(ox + 5 * s, oy + 5 * s);
                    p.lineTo(ox + 12 * s, oy + 5 * s);
                    canvas.drawPath(p, paint);
                    p.reset();
                    p.moveTo(ox + 18.5f * s, oy + 3.5f * s);
                    p.lineTo(ox + 20.5f * s, oy + 5.5f * s);
                    p.lineTo(ox + 11 * s, oy + 15 * s);
                    p.lineTo(ox + 8 * s, oy + 16 * s);
                    p.lineTo(ox + 9 * s, oy + 13 * s);
                    p.close();
                    canvas.drawPath(p, paint);
                    break;
                case ICON_SETTINGS: {
                    // Feather-style gear outline (web agSetBtn), not
                    // sun spokes: toothed ring + centre hole.
                    float cx = ox + 12 * s, cy = oy + 12 * s;
                    int teeth = 8;
                    for (int i = 0; i < teeth; i++) {
                        double a = i * Math.PI / 4 - Math.PI / 2;
                        double a1 = a - 0.30, a2 = a - 0.13, a3 = a + 0.13, a4 = a + 0.30;
                        float rIn = 6.4f * s, rOut = 9.3f * s;
                        if (i == 0) p.moveTo(cx + rIn * (float) Math.cos(a1),
                                cy + rIn * (float) Math.sin(a1));
                        else p.lineTo(cx + rIn * (float) Math.cos(a1),
                                cy + rIn * (float) Math.sin(a1));
                        p.lineTo(cx + rOut * (float) Math.cos(a2),
                                cy + rOut * (float) Math.sin(a2));
                        p.lineTo(cx + rOut * (float) Math.cos(a3),
                                cy + rOut * (float) Math.sin(a3));
                        p.lineTo(cx + rIn * (float) Math.cos(a4),
                                cy + rIn * (float) Math.sin(a4));
                    }
                    p.close();
                    canvas.drawPath(p, paint);
                    canvas.drawCircle(cx, cy, 3.1f * s, paint);
                    break;
                }
                case ICON_QR:
                    // Three finder squares + data dots, stroke only.
                    canvas.drawRoundRect(new RectF(ox + 4 * s, oy + 4 * s,
                            ox + 10 * s, oy + 10 * s), 1.5f * s, 1.5f * s, paint);
                    canvas.drawRoundRect(new RectF(ox + 14 * s, oy + 4 * s,
                            ox + 20 * s, oy + 10 * s), 1.5f * s, 1.5f * s, paint);
                    canvas.drawRoundRect(new RectF(ox + 4 * s, oy + 14 * s,
                            ox + 10 * s, oy + 20 * s), 1.5f * s, 1.5f * s, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(ox + 7 * s, oy + 7 * s, 1.3f * s, paint);
                    canvas.drawCircle(ox + 17 * s, oy + 7 * s, 1.3f * s, paint);
                    canvas.drawCircle(ox + 7 * s, oy + 17 * s, 1.3f * s, paint);
                    canvas.drawCircle(ox + 14.5f * s, oy + 14.5f * s, 1.2f * s, paint);
                    canvas.drawCircle(ox + 19 * s, oy + 14.5f * s, 1.2f * s, paint);
                    canvas.drawCircle(ox + 16.7f * s, oy + 19 * s, 1.2f * s, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case ICON_FINGERPRINT:
                    // Concentric fingerprint arcs, open at the base.
                    canvas.drawArc(new RectF(ox + 5 * s, oy + 3.5f * s,
                            ox + 19 * s, oy + 19 * s), 180, 180, false, paint);
                    line(canvas, ox, oy, s, 5, 11, 5, 16);
                    line(canvas, ox, oy, s, 19, 11, 19, 15);
                    canvas.drawArc(new RectF(ox + 8 * s, oy + 6.5f * s,
                            ox + 16 * s, oy + 16.5f * s), 180, 180, false, paint);
                    line(canvas, ox, oy, s, 8, 11.5f, 8, 19);
                    line(canvas, ox, oy, s, 16, 11.5f, 16, 18);
                    canvas.drawArc(new RectF(ox + 10.2f * s, oy + 9 * s,
                            ox + 13.8f * s, oy + 14.5f * s), 180, 180, false, paint);
                    line(canvas, ox, oy, s, 12, 12.5f, 12, 20.5f);
                    break;
                case ICON_MAIL:
                    // Envelope with a chevron flap, stroke only.
                    canvas.drawRoundRect(new RectF(ox + 3.5f * s, oy + 6 * s,
                            ox + 20.5f * s, oy + 18 * s), 2 * s, 2 * s, paint);
                    p.moveTo(ox + 4.5f * s, oy + 7.5f * s);
                    p.lineTo(ox + 12 * s, oy + 13 * s);
                    p.lineTo(ox + 19.5f * s, oy + 7.5f * s);
                    canvas.drawPath(p, paint);
                    break;
                default:
                    break;
            }
        }

        private void line(Canvas c, float ox, float oy, float s,
                          float x1, float y1, float x2, float y2) {
            c.drawLine(ox + x1 * s, oy + y1 * s, ox + x2 * s, oy + y2 * s, paint);
        }
    }
}
