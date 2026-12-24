package br.com.paginasemdia;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static br.com.paginasemdia.Look.Symbol.CLOSE;

public final class MainActivity extends Activity {
    private static final int PICK_EPUB = 364;
    private static final ExecutorService IMPORTER = Executors.newSingleThreadExecutor();
    /** Downloads do acervo em paralelo à importação local, que não deve esperar a rede. */
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2);
    /** A Activity visível; downloads iniciados antes de girar a tela avisam a nova. */
    static MainActivity current;

    ReadingStore store;
    Look ui;
    HomeScreen home;
    ReaderScreen reader;
    static final int TAB_LIBRARY = 0;
    static final int TAB_CATALOG = 1;
    static final int TAB_ACHIEVEMENTS = 2;

    int tab;
    /** Estático para sobreviver à recriação da Activity (rotação, tema). */
    static final CatalogState catalog = new CatalogState();
    CatalogScreen catalogScreen;
    boolean importing;
    File library;
    private Dialog sheet;
    private java.time.LocalDate currentDate;
    private final android.content.BroadcastReceiver clockUpdates = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            refreshDate();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        store = new ReadingStore(getSharedPreferences("reading", MODE_PRIVATE));
        ui = new Look(this, store.theme());
        library = new File(getFilesDir(), "books");
        currentDate = java.time.LocalDate.now();
        configureWindow();
        if (state != null) {
            tab = Math.max(0, Math.min(2, state.getInt("tab")));
            String bookId = state.getString("book");
            if (bookId != null) {
                try {
                    openBook(EpubBook.open(new File(library, bookId)));
                } catch (IOException e) {
                    toast("Não foi possível reabrir este livro.");
                }
            }
        }
        if (reader == null) showHome(tab);
        if (state == null) handleIntent(getIntent());
    }

    private void configureWindow() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
    }

    private void updateBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(ui.p.dark() ? 0 : light, light);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!ui.p.dark()) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    void content(View root, int background) {
        root.setBackgroundColor(background);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
        updateBars();
    }

    private void refreshDate() {
        java.time.LocalDate today = java.time.LocalDate.now();
        if (today.equals(currentDate)) return;
        currentDate = today;
        if (home != null && reader == null && tab != TAB_CATALOG) showHome(tab);
    }

    @Override protected void onStart() {
        super.onStart();
        android.content.IntentFilter dates = new android.content.IntentFilter(Intent.ACTION_DATE_CHANGED);
        dates.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        dates.addAction(Intent.ACTION_TIME_CHANGED);
        dates.addAction(Intent.ACTION_TIME_TICK);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(clockUpdates, dates, RECEIVER_NOT_EXPORTED);
        else registerReceiver(clockUpdates, dates);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshDate();
    }

    @Override protected void onPause() {
        if (reader != null) reader.save();
        super.onPause();
    }

    @Override protected void onStop() {
        unregisterReceiver(clockUpdates);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        if (reader != null) {
            reader.save();
            out.putString("book", reader.book.id);
        }
        out.putInt("tab", tab);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        if (sheet != null) sheet.dismiss();
        if (reader != null) reader.dispose();
        if (current == this) current = null;
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (reader != null || tab != TAB_LIBRARY) showHome(TAB_LIBRARY);
        else super.onBackPressed();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) importUri(intent.getData());
    }

    List<EpubBook> books() {
        List<EpubBook> books = new ArrayList<>();
        File[] directories = library.listFiles(file -> file.isDirectory() && file.getName().matches("[0-9a-f]{64}"));
        if (directories != null) {
            for (File directory : directories) {
                try {
                    books.add(EpubBook.open(directory));
                } catch (IOException e) {
                    android.util.Log.w("PaginasEmDia", "Livro local indisponível", e);
                }
            }
        }
        books.sort(Comparator.comparingLong((EpubBook book) -> store.lastOpened(book)).reversed()
                .thenComparing(book -> book.title, String.CASE_INSENSITIVE_ORDER));
        return books;
    }

    void showHome(int selected) {
        if (reader != null) {
            reader.save();
            reader.dispose();
            reader = null;
        }
        tab = selected;
        catalogScreen = null;
        home = new HomeScreen(this);
        home.show();
    }

    void openBook(EpubBook book) {
        if (reader != null) {
            reader.save();
            reader.dispose();
        }
        home = null;
        catalogScreen = null;
        store.opened(book);
        reader = new ReaderScreen(this, book);
        reader.show();
    }

    void pickBook() {
        if (importing) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES,
                        new String[]{"application/epub+zip", "application/zip", "application/octet-stream"});
        try {
            startActivityForResult(intent, PICK_EPUB);
        } catch (ActivityNotFoundException e) {
            toast("Não há um seletor de arquivos disponível.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_EPUB && result == RESULT_OK && data != null && data.getData() != null) importUri(data.getData());
    }

    private void importUri(Uri uri) {
        if (importing) return;
        if (!"content".equals(uri.getScheme()) && !"file".equals(uri.getScheme())) {
            toast("Escolha um arquivo EPUB no aparelho.");
            return;
        }
        importing = true;
        if (home != null) home.updateImporting();
        IMPORTER.execute(() -> {
            EpubBook book = null;
            String error = "Não foi possível abrir o EPUB.";
            try (InputStream source = getContentResolver().openInputStream(uri)) {
                if (source == null) throw new IOException("O arquivo selecionado não está disponível.");
                book = EpubBook.importBook(source, displayName(uri), library, getCacheDir());
            } catch (IOException e) {
                if (e.getMessage() != null && !e.getMessage().contains("\\") && !e.getMessage().contains("/")) {
                    error = e.getMessage();
                }
                android.util.Log.w("PaginasEmDia", "Falha ao importar EPUB", e);
            } catch (RuntimeException | StackOverflowError e) {
                android.util.Log.w("PaginasEmDia", "EPUB inválido", e);
            }
            EpubBook imported = book;
            String message = error;
            runOnUiThread(() -> {
                importing = false;
                if (isDestroyed() || isFinishing()) return;
                if (home != null) home.updateImporting();
                if (imported != null) openBook(imported);
                else toast(message);
            });
        });
    }

    /** O livro do acervo que já está na biblioteca, ou null. */
    EpubBook ownedBook(Catalog.Entry entry) {
        String id = store.catalogBook(entry.key());
        if (!id.matches("[0-9a-f]{64}")) return null;
        File directory = new File(library, id);
        if (!directory.isDirectory()) return null;
        try {
            return EpubBook.open(directory);
        } catch (IOException e) {
            return null;
        }
    }

    /** Baixa um livro do acervo direto para o importador, sem gravar o EPUB em pastas públicas. */
    void downloadBook(Catalog.Entry entry, boolean openAfter) {
        if (catalog.downloading.contains(entry.key())) return;
        catalog.downloading.add(entry.key());
        if (catalogScreen != null) catalogScreen.render();
        toast("Baixando “" + entry.title() + "”…");
        DOWNLOADS.execute(() -> {
            EpubBook book = null;
            String error = "";
            try (InputStream source = Net.open(entry.epub(), 128L * EpubBook.MIB)) {
                book = EpubBook.importBook(source, Catalog.safeFileName(entry.title()), library, getCacheDir());
            } catch (IOException e) {
                error = friendly(e, "Não foi possível baixar o livro.");
                android.util.Log.w("PaginasEmDia", "Falha ao baixar do acervo", e);
            } catch (RuntimeException | StackOverflowError e) {
                error = "O livro baixado não pôde ser aberto.";
                android.util.Log.w("PaginasEmDia", "EPUB do acervo inválido", e);
            }
            EpubBook downloaded = book;
            String message = error;
            if (downloaded != null) store.linkCatalog(entry.key(), downloaded.id);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                catalog.downloading.remove(entry.key());
                MainActivity target = current;
                if (target == null || target.isDestroyed() || target.isFinishing()) return;
                if (downloaded == null) target.toast(message);
                else if (openAfter && target.reader == null && target.tab == TAB_CATALOG) target.openBook(downloaded);
                else target.toast("“" + downloaded.title + "” está na sua biblioteca.");
                if (target.catalogScreen != null) target.catalogScreen.render();
            });
        });
    }

    /** Mensagem de erro para a pessoa, sem caminhos nem detalhes internos. */
    static String friendly(IOException e, String fallback) {
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException) {
            return "Sem conexão com a internet. Verifique a rede e tente de novo.";
        }
        if (e instanceof java.net.SocketTimeoutException) return "O acervo demorou demais para responder. Tente de novo.";
        if (e instanceof javax.net.ssl.SSLException) return "Não foi possível abrir uma conexão segura com o acervo.";
        String text = e.getMessage();
        if (text != null && !text.contains("/") && !text.contains("\\") && !text.contains("http") && text.length() < 120) {
            return text;
        }
        return fallback;
    }

    private String displayName(Uri uri) {
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) return cursor.getString(0);
            } catch (RuntimeException ignored) {
                // The EPUB metadata can supply the title.
            }
        }
        String tail = uri.getLastPathSegment();
        return tail == null ? "Livro" : tail.substring(tail.lastIndexOf('/') + 1);
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    void settings() {
        SettingsSheet.show(this);
    }

    void changeAppearance() {
        ui = new Look(this, store.theme());
        if (reader == null) showHome(tab);
        else reader.restyle();
    }

    void closeSheet() {
        if (sheet != null) sheet.dismiss();
    }

    Dialog showSheet(String title, LinearLayout body) {
        closeSheet();
        sheet = new Dialog(this);
        LinearLayout panel = ui.col();
        ui.padding(panel, ui.compact() ? 14 : 20, ui.landscape() ? 6 : 14);
        panel.setBackground(ui.rounded(ui.p.paper(), 22));
        LinearLayout bar = ui.row();
        android.widget.TextView heading = ui.text(title, ui.compact() ? 20 : 23, ui.p.ink());
        heading.setTypeface(Look.SERIF_BOLD);
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(ui.iconButton(CLOSE, "Fechar", this::closeSheet));
        panel.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(ui.space(ui.landscape() ? 3 : 10));
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int available = ui.d(getResources().getConfiguration().screenHeightDp);
                int maxHeight = Math.min(ui.d(525), Math.min(available - ui.d(95), MeasureSpec.getSize(heightMeasureSpec)));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
            }
        };
        scroll.setFillViewport(false);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        sheet.setContentView(panel);
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.48f);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        sheet.show();
        if (window != null) {
            int width = ui.d(getResources().getConfiguration().screenWidthDp);
            window.setLayout(Math.min(width - ui.d(24), ui.d(510)), -2);
        }
        return sheet;
    }
}
