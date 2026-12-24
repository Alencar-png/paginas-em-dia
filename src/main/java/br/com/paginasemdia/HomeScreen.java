package br.com.paginasemdia;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static br.com.paginasemdia.Look.Symbol.*;

final class HomeScreen {
    private final MainActivity activity;
    private final Look ui;
    private final Look.Palette p;
    private final ReadingStore.Stats stats;
    private final List<View> importButtons = new ArrayList<>();

    HomeScreen(MainActivity activity) {
        this.activity = activity;
        ui = activity.ui;
        p = ui.p;
        stats = activity.store.stats(LocalDate.now());
    }

    void show() {
        LinearLayout root = ui.col();
        root.addView(header(), new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroller = new ScrollView(activity);
        scroller.setClipToPadding(false);
        scroller.setFillViewport(true);
        scroller.setVerticalScrollBarEnabled(false);
        LinearLayout content = ui.col();
        int gutter = ui.d(ui.compact() ? 14 : 22);
        content.setPadding(gutter, ui.d(8), gutter, ui.d(23));
        scroller.addView(content, new ScrollView.LayoutParams(-1, -2));

        switch (activity.tab) {
            case MainActivity.TAB_ACHIEVEMENTS -> buildAchievements(content);
            case MainActivity.TAB_CATALOG -> new CatalogScreen(activity, scroller).build(content);
            default -> buildLibrary(content);
        }

        root.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(ui.separator());
        root.addView(navigation(), new LinearLayout.LayoutParams(-1, ui.d(ui.compact() ? 74 : 64)));
        activity.content(root, p.base());
        updateImporting();
    }

    private LinearLayout header() {
        LinearLayout bar = ui.row();
        ui.padding(bar, ui.compact() ? 14 : 20, ui.landscape() ? 2 : 8);
        View logo = ui.icon(BOOK, p.onAccent(), 22);
        logo.setBackground(ui.rounded(p.accent(), 12));
        bar.addView(logo, new LinearLayout.LayoutParams(ui.d(41), ui.d(41)));
        TextView brand = ui.text("Páginas em Dia", 23, p.ink());
        brand.setTypeface(Look.SERIF_BOLD);
        brand.setPadding(ui.d(11), 0, ui.d(7), 0);
        ui.fit(brand, 14, 23);
        bar.addView(brand, new LinearLayout.LayoutParams(0, ui.d(46), 1));
        brand.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(ui.iconButton(GEAR, "Ajustes de leitura", activity::settings));
        return bar;
    }

    private void buildLibrary(LinearLayout content) {
        content.addView(goalCard(), new LinearLayout.LayoutParams(-1, -2));
        List<EpubBook> books = activity.books();
        LinearLayout heading = ui.row();
        TextView title = heading("Biblioteca");
        ui.fit(title, 16, 28);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(0, 0, ui.d(8), 0);
        heading.addView(title, new LinearLayout.LayoutParams(0, ui.d(50), 1));
        if (!books.isEmpty()) {
            View add = ui.compact() ? ui.iconButton(PLUS, "Importar EPUB", activity::pickBook)
                    : ui.action("Importar EPUB", PLUS, true, activity::pickBook);
            importButtons.add(add);
            heading.addView(add);
        }
        content.addView(heading, ui.gap(-1, -2, 23));
        if (books.isEmpty()) {
            content.addView(emptyLibrary(), ui.gap(-1, -2, 13));
        } else {
            for (EpubBook book : books) content.addView(bookCard(book), ui.gap(-1, -2, 12));
        }
    }

    private LinearLayout goalCard() {
        LinearLayout card = ui.col();
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff51243b, 0xff71364e});
        gradient.setCornerRadius(ui.d(22));
        card.setBackground(gradient);
        ui.padding(card, ui.compact() ? 13 : 17, 14);
        LinearLayout top = ui.row();
        LinearLayout titleBlock = ui.col();
        TextView eyebrow = ui.label("META DIÁRIA", 11, Look.GOAL_MUTED);
        eyebrow.setLetterSpacing(.10f);
        titleBlock.setPadding(0, 0, ui.d(8), 0);
        titleBlock.addView(eyebrow);
        TextView title = ui.text(stats.today() >= ReadingStore.DAILY_GOAL ? "Meta batida!" : (ui.compact() ? "5 páginas hoje" : "Cinco páginas por dia"), ui.compact() ? 19 : 23, Look.GOAL_INK);
        title.setTypeface(Look.SERIF_BOLD);
        ui.fit(title, 14, 23);
        title.setGravity(Gravity.CENTER_VERTICAL);
        titleBlock.addView(title, ui.gap(-1, 36, 2));
        top.addView(titleBlock, new LinearLayout.LayoutParams(0, -2, 1));
        View emblem = ui.icon(stats.today() >= ReadingStore.DAILY_GOAL ? CHECK : FLAG, Look.GOAL_FILL, 24);
        emblem.setBackground(ui.rounded(0xff865069, 14));
        top.addView(emblem, new LinearLayout.LayoutParams(ui.d(45), ui.d(45)));
        card.addView(top);
        card.addView(ui.space(15));
        card.addView(ui.meter(stats.today(), ReadingStore.DAILY_GOAL, 8, Look.GOAL_FILL, Look.GOAL_TRACK));
        LinearLayout foot = ui.row();
        String pages = stats.today() + " de " + ReadingStore.DAILY_GOAL + " páginas";
        if (stats.today() > ReadingStore.DAILY_GOAL) pages = stats.today() + " páginas hoje";
        if (ui.compact()) pages = stats.today() + " / " + ReadingStore.DAILY_GOAL;
        TextView count = ui.label(pages, 13, Look.GOAL_INK);
        foot.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        foot.addView(ui.icon(FLAME, Look.GOAL_FILL, 17), new LinearLayout.LayoutParams(ui.d(21), ui.d(22)));
        TextView streak = ui.label(dayCount(stats.streak()) + (stats.streak() == 1 ? " seguido" : " seguidos"), 12, Look.GOAL_INK);
        streak.setPadding(ui.d(2), 0, 0, 0);
        foot.addView(streak, new LinearLayout.LayoutParams(-2, -2));
        card.addView(foot, ui.gap(-1, -2, 7));
        return card;
    }

    private LinearLayout emptyLibrary() {
        LinearLayout empty = ui.col();
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setBackground(ui.bordered(p.paper(), p.line(), 19));
        ui.padding(empty, 18, 24);
        View icon = ui.icon(BOOK, p.accent(), 31);
        icon.setBackground(ui.rounded(p.tint(), 20));
        empty.addView(icon, new LinearLayout.LayoutParams(ui.d(62), ui.d(62)));
        TextView title = ui.text("Sua estante começa aqui", 21, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        title.setGravity(Gravity.CENTER);
        empty.addView(title, ui.gap(-1, -2, 13));
        TextView message = ui.text("Baixe um clássico no Acervo ou escolha um EPUB do aparelho.", 14, p.subtle());
        message.setGravity(Gravity.CENTER);
        empty.addView(message, ui.gap(-1, -2, 7));
        View browse = ui.action("Explorar o Acervo", GLOBE, true, () -> activity.showHome(MainActivity.TAB_CATALOG));
        empty.addView(browse, ui.gap(-2, -2, 17));
        View add = ui.action("Importar EPUB", PLUS, false, activity::pickBook);
        importButtons.add(add);
        empty.addView(add, ui.gap(-2, -2, 9));
        return empty;
    }

    void updateImporting() {
        for (View button : importButtons) {
            button.setAlpha(activity.importing ? .6f : 1);
            button.setEnabled(!activity.importing);
            button.setContentDescription(activity.importing ? "Importando EPUB" : "Importar EPUB");
            if (button instanceof LinearLayout group && group.getChildAt(group.getChildCount() - 1) instanceof TextView label) {
                label.setText(activity.importing ? "Importando…" : "Importar EPUB");
            }
        }
    }

    private LinearLayout bookCard(EpubBook book) {
        LinearLayout tile = ui.row();
        ui.padding(tile, 12, 12);
        tile.setBackground(ui.ripple(ui.bordered(p.paper(), p.line(), 17), 17));
        FrameLayout cover = new FrameLayout(activity);
        cover.setBackground(ui.rounded(p.tint(), 9));
        cover.setClipToOutline(true);
        Bitmap artwork = coverBitmap(book);
        if (artwork != null) {
            ImageView image = new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImageBitmap(artwork);
            cover.addView(image, new FrameLayout.LayoutParams(-1, -1));
        } else {
            cover.addView(ui.icon(BOOK, p.accent(), 27), new FrameLayout.LayoutParams(-1, -1));
        }
        tile.addView(cover, new LinearLayout.LayoutParams(ui.d(57), ui.d(79)));

        LinearLayout details = ui.col();
        details.setPadding(ui.d(12), 0, ui.d(8), 0);
        TextView title = ui.text(book.title, 18, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(title);
        if (!book.author.isEmpty()) {
            TextView author = ui.text(book.author, 12, p.subtle());
            author.setSingleLine(true);
            author.setEllipsize(TextUtils.TruncateAt.END);
            details.addView(author, ui.gap(-1, -2, 4));
        }
        int read = activity.store.readPages(book);
        details.addView(ui.space(8));
        details.addView(ui.meter(read, book.pageCount, 5, p.accent(), p.track()));
        String progress = read == book.pageCount ? "Concluído · " + read + " págs."
                : "Pág. " + (activity.store.position(book).page() + 1) + " de " + book.pageCount + " · " + read + (read == 1 ? " lida" : " lidas");
        TextView summary = ui.label(progress, 11, read == book.pageCount ? p.green() : p.subtle());
        details.addView(summary, ui.gap(-1, -2, 4));
        tile.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        tile.addView(ui.icon(NEXT, p.accent(), 17), new LinearLayout.LayoutParams(ui.d(20), ui.d(24)));
        ui.interactive(tile, book.title + ". " + progress, () -> activity.openBook(book));
        return tile;
    }

    private Bitmap coverBitmap(EpubBook book) {
        if (book.cover.isEmpty()) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        String path = book.assetFile(book.cover).getAbsolutePath();
        BitmapFactory.decodeFile(path, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > ui.d(225)) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(path, options);
    }

    private void buildAchievements(LinearLayout content) {
        content.addView(heading("Conquistas"));
        LinearLayout level = ui.col();
        level.setBackground(ui.bordered(p.tile(), p.line(), 19));
        ui.padding(level, 16, 15);
        LinearLayout levelTitle = ui.row();
        TextView number = ui.text("Nível " + stats.level(), 25, p.ink());
        number.setTypeface(Look.SERIF_BOLD);
        levelTitle.addView(number, new LinearLayout.LayoutParams(0, -2, 1));
        levelTitle.addView(ui.icon(STAR, p.accent(), 22), new LinearLayout.LayoutParams(ui.d(29), ui.d(27)));
        levelTitle.addView(ui.label(stats.xp() + " XP", 14, p.accent()));
        level.addView(levelTitle);
        int next = stats.xp() % ReadingStore.XP_PER_LEVEL;
        level.addView(ui.space(12));
        level.addView(ui.meter(next, ReadingStore.XP_PER_LEVEL, 7, p.accent(), p.track()));
        level.addView(ui.text((ReadingStore.XP_PER_LEVEL - next) + " XP para o próximo nível", 13, p.subtle()), ui.gap(-1, -2, 7));
        content.addView(level, ui.gap(-1, -2, 13));

        LinearLayout streaks = ui.row();
        LinearLayout now = streakTile("Sequência atual", stats.streak());
        LinearLayout best = streakTile("Recorde", stats.best());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        params.rightMargin = ui.d(9);
        streaks.addView(now, params);
        streaks.addView(best, new LinearLayout.LayoutParams(0, -1, 1));
        content.addView(streaks, ui.gap(-1, -2, 11));

        TextView badgeHeader = ui.text("Medalhas", 21, p.ink());
        badgeHeader.setTypeface(Look.SERIF_BOLD);
        content.addView(badgeHeader, ui.gap(-1, -2, 22));
        badge(content, BOOK, "Primeira página", "Leia a primeira página.", stats.distinctPages(), 1);
        badge(content, FLAG, "Meta batida", "Leia cinco páginas no mesmo dia.", stats.goals(), 1);
        badge(content, FLAME, "Três dias seguidos", "Leia por três dias consecutivos.", stats.best(), 3);
        badge(content, FLAME, "Uma semana de leitura", "Leia por sete dias consecutivos.", stats.best(), 7);
        badge(content, STAR, "Cinquenta páginas", "Leia cinquenta páginas diferentes.", stats.distinctPages(), 50);
        badge(content, TROPHY, "Primeiro livro concluído", "Leia todas as páginas de um livro.", stats.completed(), 1);
    }

    private LinearLayout streakTile(String title, int count) {
        LinearLayout tile = ui.col();
        ui.padding(tile, 12, 12);
        tile.setBackground(ui.bordered(p.paper(), p.line(), 16));
        tile.addView(ui.label(title, 12, p.subtle()));
        tile.addView(ui.label(dayCount(count), 19, p.accent()), ui.gap(-1, -2, 5));
        return tile;
    }

    private void badge(LinearLayout content, Look.Symbol symbol, String title, String subtitle, int current, int target) {
        boolean unlocked = current >= target;
        LinearLayout tile = ui.row();
        ui.padding(tile, 11, 11);
        tile.setBackground(ui.bordered(p.paper(), p.line(), 14));
        View icon = ui.icon(symbol, unlocked ? p.onAccent() : p.accent(), 20);
        icon.setBackground(ui.rounded(unlocked ? p.accent() : p.tint(), 12));
        tile.addView(icon, new LinearLayout.LayoutParams(ui.d(42), ui.d(42)));
        LinearLayout details = ui.col();
        details.setPadding(ui.d(10), 0, ui.d(8), 0);
        details.addView(ui.label(title, 15, p.ink()));
        details.addView(ui.text(subtitle, 12, p.subtle()), ui.gap(-1, -2, 4));
        tile.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        TextView status = ui.label(unlocked ? "Obtida" : current + "/" + target, 11, unlocked ? p.green() : p.subtle());
        if (ui.compact()) details.addView(status, ui.gap(-1, -2, 4));
        else tile.addView(status);
        content.addView(tile, ui.gap(-1, -2, 8));
    }

    private TextView heading(String name) {
        TextView title = ui.text(name, ui.compact() ? 23 : 29, p.ink());
        title.setTypeface(Look.SERIF_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }

    private static String dayCount(int days) {
        return days + (days == 1 ? " dia" : " dias");
    }

    private LinearLayout navigation() {
        LinearLayout bar = ui.row();
        ui.padding(bar, 13, 6);
        bar.setBackgroundColor(p.paper());
        bar.addView(tab(BOOK, "Biblioteca", MainActivity.TAB_LIBRARY), new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(0, -1, 1);
        middle.leftMargin = ui.d(7);
        bar.addView(tab(GLOBE, "Acervo", MainActivity.TAB_CATALOG), middle);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -1, 1);
        right.leftMargin = ui.d(7);
        bar.addView(tab(TROPHY, "Conquistas", MainActivity.TAB_ACHIEVEMENTS), right);
        return bar;
    }

    private View tab(Look.Symbol symbol, String label, int target) {
        boolean selected = activity.tab == target;
        int color = selected ? p.accent() : p.subtle();
        LinearLayout item = ui.compact() ? ui.col() : ui.row();
        item.setGravity(Gravity.CENTER);
        item.setSelected(selected);
        item.setBackground(ui.ripple(ui.rounded(selected ? p.tint() : p.paper(), 13), 13));
        item.addView(ui.icon(symbol, color, 21), new LinearLayout.LayoutParams(ui.d(24), ui.d(24)));
        TextView title = ui.label(label, 13, color);
        title.setGravity(Gravity.CENTER);
        if (ui.compact()) {
            ui.fit(title, 11, 13);
            item.addView(title, ui.gap(-1, 25, 1));
        } else {
            title.setPadding(ui.d(6), 0, 0, 0);
            item.addView(title);
        }
        ui.interactive(item, label, () -> {
            if (!selected) activity.showHome(target);
        });
        return item;
    }
}
