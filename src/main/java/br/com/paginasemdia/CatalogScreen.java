package br.com.paginasemdia;

import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static br.com.paginasemdia.Look.Symbol.*;

/** Aba Acervo: busca livros em domínio público, mostra a ficha e baixa para a biblioteca. */
final class CatalogScreen {
    private static final ExecutorService LOADER = Executors.newCachedThreadPool();
    private static final int MAX_LISTING = 4 * 1024 * 1024;

    private final MainActivity activity;
    private final ScrollView scroller;
    private final Look ui;
    private final Look.Palette p;
    private final CatalogState state;
    private LinearLayout results;

    CatalogScreen(MainActivity activity, ScrollView scroller) {
        this.activity = activity;
        this.scroller = scroller;
        ui = activity.ui;
        p = ui.p;
        state = activity.catalog;
    }

    void build(LinearLayout content) {
        activity.catalogScreen = this;
        TextView title = ui.text("Acervo", ui.compact() ? 23 : 29, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        content.addView(title, ui.gap(-1, -2, 6));
        TextView intro = ui.text("Livros gratuitos e em domínio público do Project Gutenberg e da Wikisource. "
                + "Toque em um livro para ver a ficha e baixar.", 14, p.subtle());
        intro.setLineSpacing(0, 1.15f);
        content.addView(intro, ui.gap(-1, -2, 6));
        content.addView(sources(), ui.gap(-1, -2, 14));
        content.addView(searchRow(), ui.gap(-1, -2, 10));
        results = ui.col();
        content.addView(results, ui.gap(-1, -2, 14));
        if (!state.loaded && !state.loading) load(false);
        else render();
    }

    private View sources() {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = ui.row();
        for (int i = 0; i < Catalog.SOURCES.length; i++) {
            int index = i;
            Catalog.Source source = Catalog.SOURCES[i];
            boolean selected = state.source == i;
            TextView chip = ui.label(source.label(), 13, selected ? p.onAccent() : p.accent());
            chip.setGravity(Gravity.CENTER);
            chip.setSelected(selected);
            ui.padding(chip, 14, 0);
            chip.setBackground(ui.ripple(ui.rounded(selected ? p.accent() : p.tint(), 18), 18));
            ui.interactive(chip, source.label() + (selected ? ", selecionado" : ""), () -> {
                if (index == state.source) return;
                state.source = index;
                state.reset();
                activity.showHome(MainActivity.TAB_CATALOG);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, ui.d(40));
            if (i > 0) params.leftMargin = ui.d(7);
            row.addView(chip, params);
        }
        scroll.addView(row);
        LinearLayout block = ui.col();
        block.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = ui.text(Catalog.SOURCES[state.source].description(), 12, p.subtle());
        block.addView(hint, ui.gap(-1, -2, 7));
        return block;
    }

    private View searchRow() {
        EditText field = new EditText(activity);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setSingleLine(true);
        field.setHint("Título ou autor");
        field.setContentDescription("Buscar no acervo por título ou autor");
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        field.setText(state.query);
        field.setTextColor(p.ink());
        field.setHintTextColor(p.subtle());
        field.setTextSize(16);
        field.setBackground(ui.bordered(p.paper(), p.line(), 12));
        field.setMinimumHeight(ui.d(50));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        ui.padding(field, 12, 6);
        Runnable search = () -> {
            String term = field.getText().toString().trim();
            activity.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
            if (term.equals(state.query) && state.loaded) return;
            state.query = term;
            state.reset();
            load(false);
        };
        field.setOnEditorActionListener((view, id, event) -> {
            if (event == null || event.getAction() == android.view.KeyEvent.ACTION_UP) search.run();
            return true;
        });
        LinearLayout row = ui.row();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.rightMargin = ui.d(8);
        row.addView(field, params);
        row.addView(ui.iconButton(SEARCH, "Buscar", search));
        return row;
    }

    private void load(boolean more) {
        Catalog.Source source = Catalog.SOURCES[state.source];
        String url = more ? state.next : source.url(state.query);
        if (url.isEmpty() || state.loading) return;
        state.loading = true;
        state.error = "";
        int token = ++state.token;
        render();
        LOADER.execute(() -> {
            Catalog.Page page = null;
            String error = "";
            try {
                page = source.parse(Net.text(url, MAX_LISTING), url);
            } catch (IOException e) {
                error = MainActivity.friendly(e, "Não foi possível abrir o acervo.");
                android.util.Log.w("PaginasEmDia", "Falha ao listar o acervo", e);
            } catch (RuntimeException e) {
                error = "O acervo respondeu em um formato inesperado.";
                android.util.Log.w("PaginasEmDia", "Resposta inesperada do acervo", e);
            }
            Catalog.Page loaded = page;
            String message = error;
            activity.runOnUiThread(() -> {
                if (token != state.token) return;
                state.loading = false;
                state.loaded = true;
                if (loaded != null) {
                    state.entries.addAll(loaded.entries());
                    state.next = loaded.next();
                    if (loaded.total() >= 0) state.total = loaded.total();
                } else {
                    state.error = message;
                }
                MainActivity current = MainActivity.current;
                if (current != null && current.catalogScreen != null && !current.isDestroyed()) current.catalogScreen.render();
            });
        });
    }

    void render() {
        if (results == null) return;
        results.removeAllViews();
        if (state.total > 0 && !state.entries.isEmpty()) {
            String count = NumberFormat.getIntegerInstance(new Locale("pt", "BR")).format(state.total);
            results.addView(ui.label(count + (state.total == 1 ? " livro encontrado" : " livros encontrados"), 12, p.subtle()));
        }
        for (Catalog.Entry entry : state.entries) results.addView(card(entry), ui.gap(-1, -2, 10));
        if (state.loading) {
            results.addView(message(state.entries.isEmpty() ? "Abrindo o acervo…" : "Carregando mais livros…", null, null), ui.gap(-1, -2, 12));
        } else if (!state.error.isEmpty()) {
            results.addView(message(state.error, "Tentar de novo", () -> load(!state.entries.isEmpty())), ui.gap(-1, -2, 12));
        } else if (state.loaded && state.entries.isEmpty()) {
            results.addView(message("Nenhum livro encontrado. Tente outro título, o sobrenome do autor ou outra fonte.", null, null),
                    ui.gap(-1, -2, 12));
        } else if (!state.next.isEmpty()) {
            View more = ui.action("Mostrar mais livros", DOWN, false, () -> load(true));
            results.addView(more, ui.gap(-1, -2, 14));
        }
    }

    private View message(String text, String action, Runnable callback) {
        LinearLayout box = ui.col();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(ui.bordered(p.paper(), p.line(), 17));
        ui.padding(box, 16, 18);
        TextView label = ui.text(text, 14, p.subtle());
        label.setGravity(Gravity.CENTER);
        box.addView(label);
        if (action != null) box.addView(ui.action(action, null, true, callback), ui.gap(-2, -2, 12));
        return box;
    }

    private View cover(Catalog.Entry entry, int width, int height) {
        FrameLayout frame = new FrameLayout(activity);
        frame.setClipToOutline(true);
        if (entry.cover().isEmpty()) {
            // Sem capa na fonte: uma capa tipográfica com o título, na cor do app.
            frame.setBackground(ui.rounded(p.accent(), 9));
            TextView name = ui.text(entry.title(), width > ui.d(80) ? 14 : 9, p.onAccent());
            name.setTypeface(Look.SERIF_BOLD);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(5);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(ui.d(5), ui.d(5), ui.d(5), ui.d(5));
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.addView(name, new FrameLayout.LayoutParams(-1, -1));
            return frame;
        }
        frame.setBackground(ui.rounded(p.tint(), 9));
        frame.addView(ui.icon(BOOK, p.accent(), 25), new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        Covers.load(image, entry.cover(), Math.max(width, height), activity.getCacheDir());
        return frame;
    }

    private View card(Catalog.Entry entry) {
        LinearLayout tile = ui.row();
        ui.padding(tile, 12, 12);
        tile.setBackground(ui.ripple(ui.bordered(p.paper(), p.line(), 17), 17));
        tile.addView(cover(entry, ui.d(57), ui.d(79)), new LinearLayout.LayoutParams(ui.d(57), ui.d(79)));
        LinearLayout details = ui.col();
        details.setPadding(ui.d(12), 0, ui.d(8), 0);
        TextView title = ui.text(entry.title(), 17, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(title);
        if (!entry.author().isEmpty()) {
            TextView author = ui.text(entry.author(), 12, p.subtle());
            author.setSingleLine(true);
            author.setEllipsize(TextUtils.TruncateAt.END);
            details.addView(author, ui.gap(-1, -2, 4));
        }
        TextView meta = ui.label(meta(entry), 11, p.subtle());
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(meta, ui.gap(-1, -2, 6));
        tile.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        tile.addView(primaryButton(entry, true));
        ui.interactive(tile, entry.title() + (entry.author().isEmpty() ? "" : ", de " + entry.author()) + ". Ver ficha",
                () -> details(entry));
        return tile;
    }

    private String meta(Catalog.Entry entry) {
        StringBuilder text = new StringBuilder(Catalog.languageName(entry.language()));
        if (entry.downloads() > 0) {
            if (text.length() > 0) text.append(" · ");
            text.append(NumberFormat.getIntegerInstance(new Locale("pt", "BR")).format(entry.downloads())).append(" downloads");
        }
        return text.toString();
    }

    /** Baixar, "Baixando…" ou Ler, conforme o livro já esteja na biblioteca. */
    private View primaryButton(Catalog.Entry entry, boolean compact) {
        EpubBook owned = activity.ownedBook(entry);
        if (owned != null) {
            return compact ? ui.iconButton(BOOK, "Ler " + entry.title(), () -> activity.openBook(owned))
                    : ui.action("Ler agora", BOOK, true, () -> {
                        activity.closeSheet();
                        activity.openBook(owned);
                    });
        }
        boolean busy = state.downloading.contains(entry.key());
        View button = compact ? ui.iconButton(DOWNLOAD, busy ? "Baixando " + entry.title() : "Baixar " + entry.title(),
                () -> activity.downloadBook(entry, false))
                : ui.action(busy ? "Baixando…" : "Baixar e ler", DOWNLOAD, true, () -> {
                    activity.closeSheet();
                    activity.downloadBook(entry, true);
                });
        button.setEnabled(!busy);
        button.setAlpha(busy ? .5f : 1);
        return button;
    }

    private void details(Catalog.Entry entry) {
        LinearLayout body = ui.col();
        LinearLayout top = ui.row();
        top.setGravity(Gravity.TOP);
        top.addView(cover(entry, ui.d(96), ui.d(140)), new LinearLayout.LayoutParams(ui.d(96), ui.d(140)));
        LinearLayout info = ui.col();
        info.setPadding(ui.d(14), 0, 0, 0);
        TextView title = ui.text(entry.title(), 19, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        info.addView(title);
        if (!entry.author().isEmpty()) info.addView(ui.text(entry.author(), 14, p.subtle()), ui.gap(-1, -2, 6));
        String meta = meta(entry);
        if (!meta.isEmpty()) info.addView(ui.label(meta, 12, p.accent()), ui.gap(-1, -2, 8));
        info.addView(ui.text("Fonte: " + entry.credit(), 12, p.subtle()), ui.gap(-1, -2, 6));
        top.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(top);
        if (!entry.summary().isEmpty()) {
            TextView summary = ui.text(entry.summary(), 14, p.ink());
            summary.setLineSpacing(0, 1.2f);
            body.addView(summary, ui.gap(-1, -2, 14));
        }
        body.addView(primaryButton(entry, false), ui.gap(-1, -2, 16));
        TextView note = ui.text("Obra em domínio público. O arquivo vai para a sua biblioteca e fica disponível sem internet.",
                12, p.subtle());
        body.addView(note, ui.gap(-1, -2, 10));
        activity.showSheet("Ficha do livro", body);
    }
}
