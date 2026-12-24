package br.com.paginasemdia;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;

import static br.com.paginasemdia.Look.Symbol.*;

final class ReaderScreen {
    private final MainActivity activity;
    final EpubBook book;
    private Look ui;
    private Look.Palette p;
    private PageView web;
    private TextView chapterName;
    private LinearLayout footer;
    private int page;
    private LinearLayout bookmarkSlot;
    String lastSearch = "";
    private String match = "";
    private float offset;
    private boolean ready;
    private boolean rendered;
    private int loadToken;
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
        web = new PageView();
        configureReader(web);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(ui.separator());
        footer = ui.col();
        ui.padding(footer, ui.compact() ? 10 : 16, ui.landscape() ? 2 : 8);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        activity.content(root, p.paper());
        loadPage();
    }

    private LinearLayout toolbar() {
        LinearLayout bar = ui.row();
        ui.padding(bar, ui.compact() ? 4 : 9, ui.landscape() ? 1 : 5);
        bar.addView(ui.iconButton(BACK, "Voltar à biblioteca", () -> activity.showLibrary(false)));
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
        View previous = ui.iconButton(BACK, "Página anterior", this::previous);
        previous.setEnabled(page > 0);
        previous.setAlpha(page > 0 ? 1 : .42f);
        nav.addView(previous);
        String locationText = "Página " + (page + 1) + " de " + book.pageCount;
        LinearLayout jumpButton = ui.row();
        jumpButton.setGravity(Gravity.CENTER);
        jumpButton.setBackground(ui.ripple(ui.rounded(p.tile(), 14), 14));
        TextView location = ui.label(locationText, 14, p.accent());
        location.setGravity(Gravity.CENTER);
        ui.fit(location, 10, 14);
        jumpButton.addView(location, new LinearLayout.LayoutParams(0, -1, 1));
        jumpButton.addView(ui.icon(DOWN, p.accent(), 16), new LinearLayout.LayoutParams(ui.d(20), ui.d(24)));
        ui.padding(jumpButton, 5, 0);
        ui.interactive(jumpButton, locationText + ". Ir para a página", () -> navigation().goTo());
        LinearLayout.LayoutParams center = new LinearLayout.LayoutParams(0, ui.d(48), 1);
        center.leftMargin = center.rightMargin = ui.d(7);
        nav.addView(jumpButton, center);
        boolean last = page == book.pageCount - 1;
        View next = ui.iconButton(last ? CHECK : NEXT, last ? "Concluir" : "Próxima página", this::advance);
        nav.addView(next);
        footer.addView(nav, ui.gap(-1, -2, ui.landscape() ? 3 : 8));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void configureReader(PageView reader) {
        if (android.os.Build.VERSION.SDK_INT <= 27) {
            reader.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }
        reader.setBackgroundColor(p.paper());
        reader.setOverScrollMode(View.OVER_SCROLL_NEVER);
        reader.setHorizontalScrollBarEnabled(false);
        reader.setVerticalScrollBarEnabled(true);
        WebSettings settings = reader.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setTextZoom(100);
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
                            reader.scrollTo(0, Math.round(offset * reader.scrollLimit()));
                            ready = true;
                            if (!match.isEmpty()) reader.findAllAsync(match);
                        });
                    }
                });
            }
        });
        reader.setOnTouchListener(new View.OnTouchListener() {
            float startX;
            float startY;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        startX = event.getX();
                        startY = event.getY();
                    }
                    case MotionEvent.ACTION_UP -> {
                        float dx = event.getX() - startX;
                        float dy = event.getY() - startY;
                        if (Math.abs(dx) > ui.d(60) && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                            MotionEvent cancel = MotionEvent.obtain(event);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            reader.onTouchEvent(cancel);
                            cancel.recycle();
                            if (dx < 0) advance();
                            else previous();
                            return true;
                        }
                    }
                }
                return false;
            }
        });
    }

    private String pageUrl() {
        return EpubBook.ORIGIN + "/page/" + (page + 1);
    }

    private void loadPage() {
        ready = false;
        rendered = false;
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

    void navigate(int target, float fraction, String term) {
        if (target < 0 || target >= book.pageCount) return;
        if (target != page) {
            save();
            activity.store.rememberOrigin(book, new ReadingStore.Position(page, offset));
        }
        moveTo(target, fraction, term);
    }

    private void moveTo(int target, float fraction, String term) {
        page = target;
        offset = fraction;
        match = term;
        ready = false;
        activity.store.savePosition(book, page, offset);
        loadPage();
    }

    private void previous() {
        if (page > 0) moveTo(page - 1, 0, "");
    }

    private void advance() {
        if (!rendered) {
            if (page < book.pageCount - 1) moveTo(page + 1, 0, "");
            return;
        }
        ReadingStore.Reward reward = activity.store.markRead(book, page, LocalDate.now());
        boolean last = page == book.pageCount - 1;
        if (last) {
            save();
            activity.showLibrary(false);
        } else {
            moveTo(page + 1, 0, "");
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

    void save() {
        if (web != null && ready) {
            int extent = web.scrollLimit();
            offset = extent <= 0 ? 0 : Math.min(1, (float) web.getScrollY() / extent);
        }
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
    }

    private final class PageView extends WebView {
        PageView() {
            super(activity);
            setBackgroundColor(Color.TRANSPARENT);
        }

        int scrollLimit() {
            return Math.max(0, computeVerticalScrollRange() - computeVerticalScrollExtent());
        }
    }
}
