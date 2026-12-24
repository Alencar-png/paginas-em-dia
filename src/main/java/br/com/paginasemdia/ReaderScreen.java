package br.com.paginasemdia;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.function.Consumer;

import static br.com.paginasemdia.Look.Symbol.*;

/**
 * Leitor paginado. Cada página do livro (cerca de 220 palavras) é diagramada em colunas CSS da
 * largura exata da tela, como fazem Readium, Kindle e Play Livros. Virar a página desloca uma
 * coluna; quando a página do livro acaba, a próxima é carregada. Não existe rolagem.
 */
final class ReaderScreen {
    static final int TURN_FLIP = 0;
    static final int TURN_SLIDE = 1;
    static final int TURN_NONE = 2;

    private final MainActivity activity;
    final EpubBook book;
    private Look ui;
    private Look.Palette p;
    private FrameLayout stage;
    private PageView web;
    private ImageView cover;
    private TextView chapterName;
    private TextView location;
    private View previousButton;
    private LinearLayout navRow;
    private LinearLayout footer;
    private int page;
    /** Tela atual dentro da página do livro e quantas telas ela ocupa. */
    private int screen;
    private int screens = 1;
    private boolean landOnLast;
    private LinearLayout bookmarkSlot;
    String lastSearch = "";
    private String match = "";
    private float offset;
    private boolean ready;
    private boolean rendered;
    private boolean animating;
    private int loadToken;
    private Runnable afterLayout;
    private Bitmap shot;
    private int transitionToken;
    private ValueAnimator running;
    private volatile PageContent content;

    private record PageContent(String url, byte[] html) {}

    ReaderScreen(MainActivity activity, EpubBook book) {
        this.activity = activity;
        this.book = book;
        ReadingStore.Position position = activity.store.position(book);
        page = position.page();
        offset = position.fraction();
    }

    void show() {
        ui = activity.ui;
        p = ui.p;
        LinearLayout root = ui.col();
        root.addView(toolbar(), new LinearLayout.LayoutParams(-1, -2));
        root.addView(ui.separator());
        stage = new FrameLayout(activity);
        stage.setBackgroundColor(p.paper());
        stage.setClipChildren(true);
        web = new PageView();
        configureReader(web);
        stage.addView(web, new FrameLayout.LayoutParams(-1, -1));
        cover = new ImageView(activity);
        cover.setScaleType(ImageView.ScaleType.FIT_XY);
        cover.setBackgroundColor(p.paper());
        cover.setVisibility(View.GONE);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        stage.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(ui.separator());
        footer = ui.col();
        ui.padding(footer, ui.compact() ? 10 : 16, ui.landscape() ? 2 : 8);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        activity.content(root, p.paper());
        loadPage(null);
    }

    private LinearLayout toolbar() {
        LinearLayout bar = ui.row();
        ui.padding(bar, ui.compact() ? 4 : 9, ui.landscape() ? 1 : 5);
        bar.addView(ui.iconButton(BACK, "Voltar à biblioteca", () -> activity.showHome(MainActivity.TAB_LIBRARY)));
        LinearLayout titles = ui.col();
        titles.setPadding(ui.d(9), 0, ui.d(6), 0);
        TextView title = ui.text(book.title, 17, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setContentDescription("Lendo " + book.title);
        if (!ui.landscape()) titles.addView(title);
        chapterName = ui.text("", 12, p.subtle());
        chapterName.setSingleLine();
        chapterName.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(chapterName, ui.gap(-1, -2, 3));
        bar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        bookmarkSlot = ui.row();
        if (!ui.compact()) {
            bar.addView(bookmarkSlot, new LinearLayout.LayoutParams(ui.d(52), ui.d(48)));
        }
        bar.addView(ui.iconButton(LIST, "Sumário e busca", () -> navigation().contents()));
        View type = ui.iconButton(TYPE, "Ajustes de leitura", activity::settings);
        LinearLayout.LayoutParams controls = new LinearLayout.LayoutParams(ui.d(48), ui.d(48));
        controls.leftMargin = ui.d(5);
        bar.addView(type, controls);
        return bar;
    }

    private NavigationSheet navigation() {
        return new NavigationSheet(activity, this, page);
    }

    private void updateBookmark() {
        if (ui.compact()) return;
        boolean marked = activity.store.bookmarks(book).get(page);
        bookmarkSlot.removeAllViews();
        bookmarkSlot.addView(ui.iconButton(marked ? SAVED : BOOKMARK,
                marked ? "Remover marcador" : "Marcar página", this::toggleBookmark));
    }

    void toggleBookmark() {
        activity.store.toggleBookmark(book, page);
        updateBookmark();
    }

    private void actions() {
        updateBookmark();
        footer.removeAllViews();
        int read = activity.store.readPages(book);
        int percent = read * 100 / book.pageCount;
        LinearLayout progress = ui.row();
        TextView count = ui.label(read + " de " + book.pageCount + (read == 1 ? " lida" : " lidas"), 12, p.subtle());
        progress.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView percentage = ui.label(percent + "% lido", 12, p.accent());
        progress.addView(percentage);
        if (!ui.landscape()) {
            footer.addView(progress, new LinearLayout.LayoutParams(-1, -2));
            footer.addView(ui.space(5));
        }
        footer.addView(ui.meter(read, book.pageCount, 5, p.accent(), p.track()));

        LinearLayout nav = ui.row();
        previousButton = ui.iconButton(BACK, "Página anterior", () -> turn(false));
        nav.addView(previousButton);
        LinearLayout jumpButton = ui.row();
        jumpButton.setGravity(Gravity.CENTER);
        jumpButton.setBackground(ui.ripple(ui.rounded(p.tile(), 14), 14));
        location = ui.label("", 14, p.accent());
        location.setGravity(Gravity.CENTER);
        ui.fit(location, 10, 14);
        jumpButton.addView(location, new LinearLayout.LayoutParams(0, -1, 1));
        jumpButton.addView(ui.icon(DOWN, p.accent(), 16), new LinearLayout.LayoutParams(ui.d(20), ui.d(24)));
        ui.padding(jumpButton, 5, 0);
        ui.interactive(jumpButton, "Ir para a página", () -> navigation().goTo());
        LinearLayout.LayoutParams center = new LinearLayout.LayoutParams(0, ui.d(48), 1);
        center.leftMargin = center.rightMargin = ui.d(7);
        nav.addView(jumpButton, center);
        navRow = nav;
        footer.addView(nav, ui.gap(-1, -2, ui.landscape() ? 3 : 8));
        updateLocation();
    }

    private void updateLocation() {
        if (location == null) return;
        String text = "Página " + (page + 1) + " de " + book.pageCount;
        if (ready && screens > 1) text += " · " + (screen + 1) + "/" + screens;
        location.setText(text);
        if (location.getParent() instanceof View button) button.setContentDescription(text + ". Ir para a página");
        boolean canGoBack = page > 0 || screen > 0;
        previousButton.setEnabled(canGoBack);
        previousButton.setAlpha(canGoBack ? 1 : .42f);
        // "Concluir" só na última tela da última página.
        boolean last = page == book.pageCount - 1 && (!ready || screen == screens - 1);
        if (navRow.getChildCount() > 2) navRow.removeViewAt(2);
        navRow.addView(ui.iconButton(last ? CHECK : NEXT, last ? "Concluir" : "Próxima página", () -> turn(true)));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void configureReader(PageView reader) {
        if (android.os.Build.VERSION.SDK_INT <= 27) {
            reader.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }
        reader.setBackgroundColor(p.paper());
        reader.setOverScrollMode(View.OVER_SCROLL_NEVER);
        reader.setHorizontalScrollBarEnabled(false);
        reader.setVerticalScrollBarEnabled(false);
        WebSettings settings = reader.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setTextZoom(100);
        settings.setSupportZoom(false);
        settings.setDefaultTextEncodingName("UTF-8");
        reader.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("livro.invalid".equals(uri.getHost()) && "/jump".equals(uri.getPath())) {
                    String ref = uri.getQueryParameter("ref");
                    if (ref != null) {
                        Integer target = book.links.get(ref);
                        if (target == null && ref.indexOf('#') >= 0) target = book.links.get(ref.substring(0, ref.indexOf('#') + 1));
                        if (target != null) navigate(target, 0, "");
                        else activity.toast("Essa referência não está disponível.");
                    }
                }
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String path = uri.getPath();
                PageContent snapshot = content;
                if (request.isForMainFrame() && snapshot != null && snapshot.url().equals(uri.toString())) {
                    return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(snapshot.html()));
                }
                if ("https".equals(uri.getScheme()) && "livro.invalid".equals(uri.getHost())
                        && path != null && path.startsWith("/assets/")) {
                    String name = path.substring("/assets/".length());
                    if (EpubBook.ASSET_NAME.matcher(name).matches()) {
                        try {
                            return new WebResourceResponse(EpubBook.assetMime(name), null,
                                    new FileInputStream(book.assetFile(name)));
                        } catch (IOException ignored) {
                            // Corrupt or missing illustrations shouldn't interrupt reading.
                        }
                    }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Missing",
                        java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }

            @Override public void onPageFinished(WebView view, String url) {
                int token = loadToken;
                if (reader != web || !pageUrl().equals(url)) return;
                reader.postVisualStateCallback(token, new WebView.VisualStateCallback() {
                    @Override public void onComplete(long id) {
                        if (id != loadToken || reader != web) return;
                        reader.post(() -> {
                            if (id != loadToken || reader != web) return;
                            layoutScreens();
                        });
                    }
                });
            }
        });
        reader.setFindListener((active, matches, done) -> {
            if (done && matches > 0 && reader == web) reader.postDelayed(this::snapToScroll, 120);
        });
        reader.setOnTouchListener(new PageGestures(reader));
    }

    /** Gestos: arrastar na horizontal ou tocar nas bordas vira a página; o resto vai para a WebView. */
    private final class PageGestures implements View.OnTouchListener {
        private final PageView reader;
        private final int slop;
        private float startX;
        private float startY;
        private boolean dragging;
        private VelocityTracker velocity;

        PageGestures(PageView reader) {
            this.reader = reader;
            slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    startX = event.getX();
                    startY = event.getY();
                    dragging = false;
                    release();
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(event);
                    return false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (velocity != null) velocity.addMovement(event);
                    float dx = event.getX() - startX;
                    float dy = event.getY() - startY;
                    if (!dragging && Math.hypot(dx, dy) > slop) {
                        dragging = true;
                        cancel(event);
                    }
                    // Nada rola: o texto só muda virando a página.
                    return true;
                }
                case MotionEvent.ACTION_UP -> {
                    float dx = event.getX() - startX;
                    float dy = event.getY() - startY;
                    float vx = 0;
                    if (velocity != null) {
                        velocity.addMovement(event);
                        velocity.computeCurrentVelocity(1000);
                        vx = velocity.getXVelocity();
                    }
                    release();
                    if (dragging) {
                        boolean horizontal = Math.abs(dx) > Math.abs(dy) * 1.2f;
                        if (horizontal && (Math.abs(dx) > ui.d(48) || Math.abs(vx) > ui.d(380))) {
                            turn(dx < 0);
                        }
                        return true;
                    }
                    int type = reader.getHitTestResult().getType();
                    boolean link = type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                            || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
                    float edge = reader.getWidth() * .26f;
                    boolean quick = event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout();
                    if (!link && quick && (event.getX() < edge || event.getX() > reader.getWidth() - edge)) {
                        cancel(event);
                        turn(event.getX() > edge);
                        return true;
                    }
                    return false;
                }
                case MotionEvent.ACTION_CANCEL -> {
                    release();
                    return false;
                }
                default -> {
                    return dragging;
                }
            }
        }

        private void cancel(MotionEvent event) {
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            reader.onTouchEvent(cancel);
            cancel.recycle();
        }

        private void release() {
            if (velocity != null) {
                velocity.recycle();
                velocity = null;
            }
        }
    }

    private String pageUrl() {
        return EpubBook.ORIGIN + "/page/" + (page + 1);
    }

    /** Espera dois quadros para a WebView desenhar a tela nova antes de animar. */
    private void afterFrames(Runnable action) {
        PageView view = web;
        if (view == null) return;
        view.postOnAnimation(() -> view.postOnAnimation(() -> {
            if (view == web) action.run();
            else finishTransition();
        }));
    }

    private void loadPage(Runnable whenReady) {
        // Um salto (sumário, busca, link) no meio de uma virada cancela a animação pendente.
        if (whenReady == null && animating) finishTransition();
        ready = false;
        rendered = false;
        afterLayout = whenReady;
        loadToken++;
        chapterName.setText(book.chapterAt(page));
        actions();
        String fragment;
        try {
            fragment = new String(Files.readAllBytes(book.pageFile(page).toPath()), StandardCharsets.UTF_8);
            rendered = true;
        } catch (IOException e) {
            fragment = "<p>Não foi possível abrir esta página.</p>";
        }
        web.clearMatches();
        web.stopLoading();
        String html = ReadingPage.html(fragment, p.paper(), p.ink(), p.accent(), p.line(),
                activity.store.fontSize(), activity.store.bionic(), activity.store.sans(), activity.store.spacing());
        content = new PageContent(pageUrl(), html.getBytes(StandardCharsets.UTF_8));
        web.loadUrl(content.url());
    }

    /** Mede quantas telas a página ocupa e mostra a tela pedida. */
    private void layoutScreens() {
        if (web == null) return;
        int width = web.getWidth();
        if (width <= 0) {
            web.post(this::layoutScreens);
            return;
        }
        screens = Math.max(1, Math.round(web.horizontalRange() / (float) width));
        if (landOnLast) screen = screens - 1;
        else screen = Math.max(0, Math.min(screens - 1, Math.round(offset * (screens - 1))));
        landOnLast = false;
        web.scrollTo(screen * width, 0);
        offset = screens <= 1 ? 0 : screen / (float) (screens - 1);
        activity.store.savePosition(book, page, offset);
        ready = true;
        updateLocation();
        if (!match.isEmpty()) web.findAllAsync(match);
        Runnable next = afterLayout;
        afterLayout = null;
        if (next != null) afterFrames(next);
    }

    private void showScreen(int target) {
        screen = target;
        offset = screens <= 1 ? 0 : screen / (float) (screens - 1);
        web.scrollTo(screen * web.getWidth(), 0);
        activity.store.savePosition(book, page, offset);
        updateLocation();
    }

    /** A busca leva a WebView até o trecho encontrado; alinha a tela para não ficar entre duas colunas. */
    private void snapToScroll() {
        if (web == null || !ready || web.getWidth() <= 0) return;
        int target = Math.max(0, Math.min(screens - 1, Math.round(web.getScrollX() / (float) web.getWidth())));
        if (web.getScrollY() != 0 || web.getScrollX() != target * web.getWidth() || target != screen) showScreen(target);
    }

    void navigate(int target, float fraction, String term) {
        if (target < 0 || target >= book.pageCount) return;
        if (target != page) {
            save();
            activity.store.rememberOrigin(book, new ReadingStore.Position(page, offset));
        }
        moveTo(target, fraction, term, false, null);
    }

    private void moveTo(int target, float fraction, String term, boolean last, Runnable whenReady) {
        page = target;
        offset = fraction;
        match = term;
        landOnLast = last;
        ready = false;
        activity.store.savePosition(book, page, offset);
        loadPage(whenReady);
    }

    /** Vira uma tela para frente ou para trás, carregando a página vizinha quando necessário. */
    void turn(boolean forward) {
        if (web == null || !ready || animating) return;
        if (forward) {
            if (screen < screens - 1) {
                transition(true, done -> {
                    showScreen(screen + 1);
                    afterFrames(done);
                });
            } else {
                advance();
            }
        } else if (screen > 0) {
            transition(false, done -> {
                showScreen(screen - 1);
                afterFrames(done);
            });
        } else if (page > 0) {
            transition(false, done -> moveTo(page - 1, 0, "", true, done));
        }
    }

    private void advance() {
        if (!rendered) {
            if (page < book.pageCount - 1) transition(true, done -> moveTo(page + 1, 0, "", false, done));
            return;
        }
        ReadingStore.Reward reward = activity.store.markRead(book, page, LocalDate.now());
        boolean last = page == book.pageCount - 1;
        if (last) {
            save();
            activity.showHome(MainActivity.TAB_LIBRARY);
        } else {
            transition(true, done -> moveTo(page + 1, 0, "", false, done));
        }
        if (reward.dailyGoal() || reward.finishedBook() || reward.newLevel()) {
            StringBuilder message = new StringBuilder();
            if (reward.dailyGoal()) message.append("Meta batida! Cinco páginas lidas hoje.");
            if (reward.finishedBook()) {
                if (message.length() > 0) message.append(" ");
                message.append("Livro concluído!");
            }
            if (reward.newLevel()) {
                if (message.length() > 0) message.append(" ");
                message.append("Você subiu de nível!");
            }
            activity.toast(message.toString());
        } else if (last && reward.newCredit()) {
            activity.toast("Última página registrada.");
        }
    }

    /**
     * Fotografa a tela atual, cobre a WebView com a foto, aplica a mudança por baixo e anima a
     * troca: para frente a foto sai de cena; para trás a página nova entra por cima da foto.
     */
    private void transition(boolean forward, Consumer<Runnable> change) {
        int style = activity.store.turnStyle();
        int width = stage.getWidth();
        int height = stage.getHeight();
        if (style == TURN_NONE || width <= 0 || height <= 0) {
            change.accept(() -> {});
            return;
        }
        animating = true;
        int ticket = ++transitionToken;
        Bitmap capture;
        try {
            capture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            animating = false;
            change.accept(() -> {});
            return;
        }
        int[] origin = new int[2];
        stage.getLocationInWindow(origin);
        Rect area = new Rect(origin[0], origin[1], origin[0] + width, origin[1] + height);
        PixelCopy.request(activity.getWindow(), area, capture, result -> {
            if (web == null || ticket != transitionToken) {
                // A leitura foi fechada ou um salto cancelou esta virada.
                capture.recycle();
                return;
            }
            if (result != PixelCopy.SUCCESS) {
                capture.recycle();
                animating = false;
                change.accept(() -> {});
                return;
            }
            shot = capture;
            cover.setImageBitmap(capture);
            resetTransforms(cover);
            cover.setVisibility(View.VISIBLE);
            cover.bringToFront();
            change.accept(() -> {
                if (ticket == transitionToken) play(forward, style);
            });
        }, new Handler(Looper.getMainLooper()));
    }

    private void play(boolean forward, int style) {
        if (web == null) return;
        int width = stage.getWidth();
        View mover;
        if (forward) {
            mover = cover;
        } else {
            // A página anterior entra por cima da foto da página atual.
            stage.removeView(cover);
            stage.addView(cover, 0, new FrameLayout.LayoutParams(-1, -1));
            mover = web;
        }
        mover.setElevation(ui.d(12));
        ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
        if (style == TURN_SLIDE) {
            if (!forward) web.setTranslationX(-width);
            animator.setDuration(300);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                float t = (float) a.getAnimatedValue();
                mover.setTranslationX(forward ? -width * t : -width * (1 - t));
            });
        } else {
            // Folhear: a página gira pela lombada, à esquerda, e escurece ao se afastar da luz.
            mover.setPivotX(0);
            mover.setPivotY(stage.getHeight() / 2f);
            mover.setCameraDistance(width * 14f);
            if (!forward) web.setRotationY(-92);
            animator.setDuration(420);
            animator.setInterpolator(new PathInterpolator(.3f, .05f, .25f, 1f));
            animator.addUpdateListener(a -> {
                float t = (float) a.getAnimatedValue();
                float turned = forward ? t : 1 - t;
                mover.setRotationY(-92 * turned);
                if (forward) {
                    int shade = Math.round(150 * turned);
                    cover.setColorFilter(new PorterDuffColorFilter(Color.argb(shade, 0, 0, 0), PorterDuff.Mode.SRC_ATOP));
                }
            });
        }
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (running == animation) finishTransition();
            }
        });
        running = animator;
        animator.start();
    }

    private void finishTransition() {
        transitionToken++;
        if (running != null) {
            ValueAnimator stopping = running;
            running = null;
            stopping.cancel();
        }
        if (cover != null) {
            cover.setVisibility(View.GONE);
            cover.setImageDrawable(null);
            cover.clearColorFilter();
            resetTransforms(cover);
            cover.bringToFront();
        }
        if (web != null) resetTransforms(web);
        if (shot != null) {
            shot.recycle();
            shot = null;
        }
        animating = false;
    }

    private static void resetTransforms(View view) {
        view.setTranslationX(0);
        view.setRotationY(0);
        view.setElevation(0);
    }

    void save() {
        if (web != null && ready) offset = screens <= 1 ? 0 : screen / (float) (screens - 1);
        activity.store.savePosition(book, page, offset);
    }

    void restyle() {
        save();
        dispose();
        show();
    }

    void dispose() {
        if (web == null) return;
        PageView closing = web;
        web = null;
        closing.stopLoading();
        if (closing.getParent() instanceof android.view.ViewGroup parent) parent.removeView(closing);
        closing.destroy();
        finishTransition();
    }

    private final class PageView extends WebView {
        PageView() {
            super(activity);
            setBackgroundColor(Color.TRANSPARENT);
        }

        int horizontalRange() {
            return computeHorizontalScrollRange();
        }

        private final Runnable realign = ReaderScreen.this::snapToScroll;

        /** Leitor de tela, busca ou alças de seleção podem rolar a WebView: volta para a coluna inteira. */
        @Override protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            if (this != web || !ready || animating || getWidth() <= 0) return;
            if (l % getWidth() != 0 || t != 0) {
                removeCallbacks(realign);
                postDelayed(realign, 180);
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (oldw > 0 && (w != oldw || h != oldh) && this == web && ready) {
                post(() -> {
                    if (this != web) return;
                    save();
                    loadPage(null);
                });
            }
        }
    }
}
