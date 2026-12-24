package br.com.paginasemdia;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Look {
    static final Typeface SERIF = Typeface.create("serif", Typeface.NORMAL);
    static final Typeface SERIF_BOLD = Typeface.create("serif", Typeface.BOLD);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final int GOAL_INK = 0xfffff4eb;
    static final int GOAL_MUTED = 0xfff0d5e0;
    static final int GOAL_FILL = 0xffffbf91;
    static final int GOAL_TRACK = 0xff865067;

    record Palette(String title, boolean dark, int base, int paper, int tile, int ink,
                   int subtle, int accent, int onAccent, int tint, int line, int track, int green) {}

    static final Palette[] PALETTES = {
            new Palette("Claro", false, 0xfffbf7f1, 0xfffffcf8, 0xfff4ece7, 0xff302526,
                    0xff6c5d60, 0xff72344c, 0xfffff8f5, 0xfff2dfe7, 0xffe5d9d5, 0xffe8dcd9, 0xff30614a),
            new Palette("Escuro", true, 0xff1f1a1e, 0xff231e22, 0xff30262c, 0xfff8ebec,
                    0xffc6b4bd, 0xfff1afc9, 0xff461f31, 0xff4e3040, 0xff4a3b43, 0xff493b43, 0xffa9d8b9),
            new Palette("Sépia", false, 0xfff0e4cb, 0xfffbefd5, 0xffeaddc0, 0xff3d2c1f,
                    0xff68513c, 0xff773d41, 0xfffff4dc, 0xffead2c0, 0xffd8c5a8, 0xffdecaae, 0xff3d6244)
    };

    enum Symbol { BOOK, TROPHY, PLUS, GEAR, BACK, NEXT, LIST, FLAME, STAR, CHECK, CLOSE, TYPE, FLAG, LOCK, BOOKMARK, SAVED, SEARCH, DOWN, GLOBE, DOWNLOAD }

    final Context context;
    final Palette p;

    Look(Context context, int theme) {
        this.context = context;
        p = PALETTES[Math.max(0, Math.min(PALETTES.length - 1, theme))];
    }

    int d(float units) { return Math.round(units * context.getResources().getDisplayMetrics().density); }

    boolean compact() {
        android.content.res.Configuration config = context.getResources().getConfiguration();
        return config.screenWidthDp < 370 || config.screenWidthDp < 350 * config.fontScale;
    }

    boolean landscape() {
        return context.getResources().getConfiguration().screenHeightDp < 420;
    }

    LinearLayout col() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    TextView text(String label, float size, int color) {
        TextView text = new TextView(context);
        text.setText(label);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setIncludeFontPadding(false);
        return text;
    }

    void fit(TextView text, int minimum, int maximum) {
        text.setMaxLines(1);
        text.setHorizontallyScrolling(false);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int maxPx = Math.round(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                maximum, context.getResources().getDisplayMetrics()));
        text.setAutoSizeTextTypeUniformWithConfiguration(d(minimum), Math.max(d(minimum) + 1, maxPx),
                1, android.util.TypedValue.COMPLEX_UNIT_PX);
    }

    TextView label(String label, float size, int color) {
        TextView text = text(label, size, color);
        text.setTypeface(MEDIUM);
        return text;
    }

    GradientDrawable rounded(int fill, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(d(radius));
        return bg;
    }

    GradientDrawable bordered(int fill, int border, int radius) {
        GradientDrawable bg = rounded(fill, radius);
        bg.setStroke(d(1), border);
        return bg;
    }

    RippleDrawable ripple(GradientDrawable surface, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(p.dark ? 0x30ffffff : 0x22000000),
                surface, rounded(0xffffffff, radius));
    }

    View space(int height) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, d(height)));
        return view;
    }

    View separator() {
        View view = new View(context);
        view.setBackgroundColor(p.line);
        view.setLayoutParams(new LinearLayout.LayoutParams(-1, d(1)));
        return view;
    }

    void padding(View view, int horizontal, int vertical) {
        view.setPadding(d(horizontal), d(vertical), d(horizontal), d(vertical));
    }

    LinearLayout.LayoutParams gap(int width, int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width < 0 ? width : d(width),
                height < 0 ? height : d(height));
        params.topMargin = d(top);
        return params;
    }

    LinearLayout action(String label, Symbol symbol, boolean primary, Runnable callback) {
        int fg = primary ? p.onAccent : p.accent;
        int bg = primary ? p.accent : p.tint;
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER);
        padding(button, 14, 0);
        button.setMinimumHeight(d(48));
        button.setMinimumWidth(d(48));
        button.setBackground(ripple(rounded(bg, 14), 14));
        if (symbol != null) {
            button.addView(icon(symbol, fg, 20), new LinearLayout.LayoutParams(d(20), d(22)));
        }
        TextView title = label(label, 14, fg);
        if (symbol != null) title.setPadding(d(8), 0, 0, 0);
        button.addView(title, new LinearLayout.LayoutParams(-2, -2));
        interactive(button, label, callback);
        return button;
    }

    View iconButton(Symbol symbol, String label, Runnable callback) {
        View view = icon(symbol, p.accent, 22);
        view.setBackground(ripple(rounded(p.tint, 14), 14));
        view.setLayoutParams(new LinearLayout.LayoutParams(d(48), d(48)));
        interactive(view, label, callback);
        return view;
    }

    View icon(Symbol symbol, int color, int size) {
        return new Icon(context, symbol, color, d(size));
    }

    void interactive(View view, String label, Runnable callback) {
        view.setContentDescription(label);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        view.setFocusable(true);
        view.setOnClickListener(e -> callback.run());
        if (view instanceof LinearLayout group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                group.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
        }
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
    }

    View meter(int amount, int total, int height, int fill, int background) {
        View meter = new View(context) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float radius = getHeight() / 2f;
                paint.setColor(background);
                canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
                if (amount > 0 && total > 0) {
                    paint.setColor(fill);
                    float width = getWidth() * Math.min(1, (float) amount / total);
                    canvas.drawRoundRect(0, 0, Math.max(getHeight(), width), getHeight(), radius, radius, paint);
                }
            }
        };
        meter.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        meter.setLayoutParams(new LinearLayout.LayoutParams(-1, d(height)));
        return meter;
    }

    private static final class Icon extends View {
        final Symbol symbol;
        final int color;
        final int size;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context context, Symbol symbol, int color, int size) {
            super(context);
            this.symbol = symbol;
            this.color = color;
            this.size = size;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.save();
            c.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            c.scale(size / 24f, size / 24f);
            paint.setColor(color);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            c.clipRect(0, 0, 24, 24);
            switch (symbol) {
                case SAVED, BOOKMARK -> {
                    if (symbol == Symbol.SAVED) paint.setStyle(Paint.Style.FILL_AND_STROKE);
                    path(c, 6, 4, 18, 4, 18, 20, 12, 16, 6, 20, 6, 4);
                }
                case SEARCH -> {
                    c.drawCircle(10.5f, 10.5f, 6.6f, paint);
                    path(c, 15.5f, 15.5f, 20, 20);
                }
                case DOWN -> path(c, 6, 9, 12, 15, 18, 9);
                case GLOBE -> {
                    c.drawCircle(12, 12, 8.5f, paint);
                    c.drawOval(8.3f, 3.5f, 15.7f, 20.5f, paint);
                    path(c, 3.5f, 12, 20.5f, 12);
                    path(c, 5, 7.5f, 19, 7.5f);
                    path(c, 5, 16.5f, 19, 16.5f);
                }
                case DOWNLOAD -> {
                    path(c, 12, 4, 12, 15);
                    path(c, 7.5f, 10.5f, 12, 15, 16.5f, 10.5f);
                    path(c, 5, 19.5f, 19, 19.5f);
                }
                case BOOK -> {
                    path(c, 12, 6, 8, 4.4f, 3, 5, 3, 18, 8, 17.4f, 12, 19, 16, 17.4f, 21, 18, 21, 5, 16, 4.4f, 12, 6, 12, 19);
                    path(c, 6, 9, 9, 9.6f);
                    path(c, 15, 9.6f, 18, 9);
                }
                case TROPHY -> {
                    path(c, 7, 4, 17, 4, 17, 10, 15, 14, 12, 15.5f, 9, 14, 7, 10, 7, 4);
                    path(c, 7, 6, 3.5f, 6, 3.5f, 9, 5, 11, 7.5f, 11);
                    path(c, 17, 6, 20.5f, 6, 20.5f, 9, 19, 11, 16.5f, 11);
                    path(c, 12, 16, 12, 20);
                    path(c, 7.5f, 20, 16.5f, 20);
                }
                case PLUS -> { path(c, 12, 5, 12, 19); path(c, 5, 12, 19, 12); }
                case BACK -> path(c, 15, 5.5f, 8.5f, 12, 15, 18.5f);
                case NEXT -> path(c, 9, 5.5f, 15.5f, 12, 9, 18.5f);
                case CLOSE -> { path(c, 6, 6, 18, 18); path(c, 18, 6, 6, 18); }
                case LIST -> {
                    for (int y = 6; y <= 18; y += 6) {
                        c.drawCircle(4, y, .6f, paint);
                        path(c, 8, y, 20, y);
                    }
                }
                case GEAR -> {
                    c.drawCircle(12, 12, 6, paint);
                    c.drawCircle(12, 12, 2, paint);
                    for (int i = 0; i < 8; i++) {
                        c.save();
                        c.rotate(i * 45f, 12, 12);
                        path(c, 12, 3.5f, 12, 6);
                        c.restore();
                    }
                }
                case FLAME -> {
                    Path flame = new Path();
                    flame.moveTo(12, 2.5f);
                    flame.cubicTo(14, 7, 18, 7, 19.5f, 13);
                    flame.cubicTo(20.5f, 17.5f, 17, 21, 12, 21);
                    flame.cubicTo(6.5f, 21, 3.5f, 17.4f, 5, 13);
                    flame.cubicTo(5.8f, 10, 8, 9.6f, 9.1f, 8);
                    flame.cubicTo(9, 10, 9.8f, 10.5f, 10.3f, 10.7f);
                    flame.cubicTo(12.2f, 8.7f, 12.6f, 5.1f, 12, 2.5f);
                    c.drawPath(flame, paint);
                }
                case STAR -> path(c, 12, 2.7f, 14.7f, 8.3f, 21, 9.3f, 16.5f, 13.8f, 17.5f, 20.4f,
                        12, 17.2f, 6.5f, 20.4f, 7.5f, 13.8f, 3, 9.3f, 9.3f, 8.3f, 12, 2.7f);
                case CHECK -> path(c, 5, 12, 10, 17, 19, 7);
                case TYPE -> {
                    path(c, 2.5f, 18, 8, 5, 13.5f, 18);
                    path(c, 4.4f, 13.5f, 11.6f, 13.5f);
                    c.drawCircle(17.9f, 15, 3, paint);
                    path(c, 21, 12, 21, 18);
                }
                case FLAG -> path(c, 6, 21, 6, 4, 13, 4, 19, 7, 19, 13, 13, 10, 6, 10);
                case LOCK -> {
                    c.drawRoundRect(6, 10, 18, 20, 2, 2, paint);
                    c.drawArc(8, 4, 16, 14, 180, 180, false, paint);
                    path(c, 8, 9, 8, 10);
                    path(c, 16, 9, 16, 10);
                    path(c, 12, 14, 12, 16);
                }
            }
            c.restore();
        }

        private void path(Canvas canvas, float... points) {
            Path path = new Path();
            path.moveTo(points[0], points[1]);
            for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
            canvas.drawPath(path, paint);
        }
    }
}
