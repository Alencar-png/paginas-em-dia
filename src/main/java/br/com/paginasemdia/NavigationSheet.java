package br.com.paginasemdia;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.IOException;
import java.util.BitSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static br.com.paginasemdia.Look.Symbol.*;

final class NavigationSheet {
    private static final ExecutorService SEARCH_WORKER = Executors.newSingleThreadExecutor();
    private final MainActivity activity;
    private final ReaderScreen reader;
    private final EpubBook book;
    private final Look ui;
    private final Look.Palette p;
    private final int page;
    private Future<?> task;
    private int request;

    NavigationSheet(MainActivity activity, ReaderScreen reader, int page) {
        this.activity = activity;
        this.reader = reader;
        this.page = page;
        book = reader.book;
        ui = activity.ui;
        p = ui.p;
    }

    private EditText input(String hint, boolean numeric) {
        EditText field = new EditText(activity);
        field.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setContentDescription(hint);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(numeric ? 8 : 120)});
        field.setTextColor(p.ink());
        field.setHintTextColor(p.subtle());
        field.setTextSize(16);
        field.setBackground(ui.bordered(p.base(), p.line(), 12));
        field.setMinimumHeight(ui.d(50));
        field.setImeOptions((numeric ? EditorInfo.IME_ACTION_GO : EditorInfo.IME_ACTION_SEARCH)
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        ui.padding(field, 12, 6);
        return field;
    }

    private LinearLayout entry(EditText field, String label, Runnable action) {
        LinearLayout row = ui.row();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.rightMargin = ui.d(8);
        row.addView(field, params);
        row.addView(ui.action(label, null, true, action));
        field.setOnEditorActionListener((view, id, event) -> {
            if (event == null || event.getAction() == android.view.KeyEvent.ACTION_UP) action.run();
            return true;
        });
        return row;
    }

    private void visit(int target) {
        activity.closeSheet();
        reader.navigate(target, 0, "");
    }

    private int number(EditText field) {
        try {
            int value = Integer.parseInt(field.getText().toString());
            if (value >= 1 && value <= book.pageCount) return value;
        } catch (NumberFormatException ignored) {
            // A partially entered number has no destination yet.
        }
        return 0;
    }

    void goTo() {
        LinearLayout body = ui.col();
        EditText field = input("Página", true);
        field.setSelectAllOnFocus(true);
        TextView preview = ui.label("", 14, p.accent());
        TextView range = ui.text("De 1 a " + book.pageCount + " · Numeração deste leitor", 13, p.subtle());
        SeekBar slider = new SeekBar(activity);
        slider.setMax(book.pageCount - 1);
        slider.setContentDescription("Percorrer páginas");
        slider.setThumbTintList(ColorStateList.valueOf(p.accent()));
        slider.setProgressTintList(ColorStateList.valueOf(p.accent()));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(p.track()));
        slider.setEnabled(book.pageCount > 1);
        CheckBox earlier = new CheckBox(activity);
        earlier.setText("Já li as páginas anteriores");
        earlier.setTextColor(p.ink());
        earlier.setTextSize(14);
        earlier.setPadding(ui.d(6), 0, 0, 0);
        earlier.setMinimumHeight(ui.d(48));
        earlier.setButtonTintList(ColorStateList.valueOf(p.accent()));
        Runnable submit = () -> {
            int value = number(field);
            if (value == 0) {
                preview.setText("Digite um número de 1 a " + book.pageCount);
                field.requestFocus();
                return;
            }
            if (earlier.isChecked()) activity.store.includePreviousPages(book, value - 1);
            visit(value - 1);
        };
        body.addView(entry(field, "Ir", submit));
        body.addView(range, ui.gap(-1, -2, 7));
        body.addView(slider, ui.gap(-1, 48, 3));
        body.addView(preview, ui.gap(-1, -2, 0));
        body.addView(earlier, ui.gap(-1, -2, 6));
        TextView detail = ui.text("Atualiza o progresso do livro sem ganhar XP ou contar para a meta diária.", 12, p.subtle());
        detail.setVisibility(View.GONE);
        earlier.setOnCheckedChangeListener((button, checked) -> detail.setVisibility(checked ? View.VISIBLE : View.GONE));
        body.addView(detail);
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            public void onTextChanged(CharSequence value, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                int destination = number(field);
                earlier.setEnabled(destination > 1);
                earlier.setAlpha(destination > 1 ? 1 : .55f);
                if (destination <= 1) earlier.setChecked(false);
                if (destination == 0) {
                    preview.setText("Escolha uma página de 1 a " + book.pageCount);
                    return;
                }
                slider.setProgress(destination - 1);
                int percent = Math.round(100f * destination / book.pageCount);
                preview.setText(percent + "% do livro · " + book.chapterAt(destination - 1));
            }
        });
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    field.setText(String.valueOf(progress + 1));
                    field.setSelection(field.length());
                }
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        field.setText(String.valueOf(page + 1));
        ReadingStore.Position origin = activity.store.origin(book);
        if (origin.page() >= 0 && origin.page() != page && origin.page() < book.pageCount) {
            body.addView(ui.action("Voltar à página " + (origin.page() + 1), BACK, false, () -> {
                activity.closeSheet();
                reader.navigate(origin.page(), origin.fraction(), "");
            }), ui.gap(-1, -2, 14));
        }
        Dialog dialog = activity.showSheet("Ir para a página", body);
        field.requestFocus();
        field.selectAll();
        if (!ui.landscape() && dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    void contents() {
        LinearLayout body = ui.col();
        body.addView(ui.action("Buscar no livro", SEARCH, false, this::search));
        body.addView(ui.action("Marcadores", BOOKMARK, false, this::bookmarks), ui.gap(-1, -2, 7));
        body.addView(ui.action("Ir para a página", NEXT, false, this::goTo), ui.gap(-1, -2, 7));
        body.addView(ui.space(12));
        body.addView(ui.separator());
        for (EpubBook.Chapter chapter : book.chapters) {
            body.addView(destination(chapter.name(), chapter.page(), () -> visit(chapter.page())));
        }
        activity.showSheet("Sumário", body);
    }

    private View destination(String text, int target, Runnable action) {
        LinearLayout row = ui.row();
        ui.padding(row, 8, 10);
        row.setMinimumHeight(ui.d(48));
        row.setBackground(ui.ripple(ui.rounded(target == page ? p.tint() : p.paper(), 11), 11));
        TextView title = ui.label(text, 14, p.ink());
        title.setPadding(0, 0, ui.d(8), 0);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(ui.label("p. " + (target + 1), 12, p.accent()));
        ui.interactive(row, text + ", página " + (target + 1), action);
        return row;
    }

    private void bookmarks() {
        LinearLayout body = ui.col();
        BitSet marks = activity.store.bookmarks(book);
        boolean marked = marks.get(page);
        body.addView(ui.action(marked ? "Remover desta página" : "Marcar esta página",
                marked ? SAVED : BOOKMARK, true, () -> {
                    reader.toggleBookmark();
                    bookmarks();
                }));
        body.addView(ui.space(12));
        if (marks.isEmpty()) body.addView(ui.text("Você ainda não marcou páginas neste livro.", 14, p.subtle()));
        for (int i = marks.nextSetBit(0); i >= 0 && i < book.pageCount; i = marks.nextSetBit(i + 1)) {
            int target = i;
            body.addView(destination(book.chapterAt(target), target, () -> visit(target)));
        }
        activity.showSheet("Marcadores", body);
    }

    private void search() {
        LinearLayout body = ui.col();
        LinearLayout results = ui.col();
        EditText query = input("Palavra ou trecho", false);
        query.setText(reader.lastSearch);
        query.setSelectAllOnFocus(true);
        body.addView(entry(query, "Buscar", () -> {
            String term = query.getText().toString().trim();
            if (BookSearch.normalize(term).isEmpty()) {
                query.setError("Digite uma palavra ou um trecho.");
                return;
            }
            activity.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
            reader.lastSearch = term;
            find(results, 0);
        }));
        body.addView(results, ui.gap(-1, -2, 12));
        Dialog dialog = activity.showSheet("Buscar no livro", body);
        dialog.setOnDismissListener(ignored -> {
            request++;
            if (task != null) task.cancel(true);
        });
        if (!reader.lastSearch.isEmpty()) {
            find(results, 0);
        }
    }

    private void find(LinearLayout results, int start) {
        int token = ++request;
        if (task != null) task.cancel(true);
        String term = reader.lastSearch;
        if (start == 0) results.removeAllViews();
        TextView loading = ui.text("Buscando…", 14, p.subtle());
        results.addView(loading);
        task = SEARCH_WORKER.submit(() -> {
            try {
                BookSearch.Batch batch = BookSearch.search(book, term, start);
                activity.runOnUiThread(() -> {
                    if (token != request || activity.isDestroyed()) return;
                    results.removeView(loading);
                    for (BookSearch.Hit hit : batch.hits()) {
                        results.addView(destination(hit.snippet(), hit.page(), () -> {
                            activity.closeSheet();
                            reader.navigate(hit.page(), 0, hit.match());
                        }));
                        results.addView(ui.separator());
                    }
                    if (results.getChildCount() == 0) {
                        results.addView(ui.text("Nenhum resultado para “" + term + "”.", 14, p.subtle()));
                    }
                    if (batch.nextPage() < book.pageCount) {
                        View more = ui.action("Mais resultados", null, false, () -> {
                            results.removeViewAt(results.getChildCount() - 1);
                            find(results, batch.nextPage());
                        });
                        results.addView(more, ui.gap(-1, -2, 8));
                    }
                });
            } catch (IOException error) {
                activity.runOnUiThread(() -> {
                    if (token == request) loading.setText("Não foi possível pesquisar todas as páginas.");
                });
            }
        });
    }
}
