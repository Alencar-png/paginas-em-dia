package br.com.paginasemdia;

import android.content.SharedPreferences;

import java.time.LocalDate;
import java.util.Base64;
import java.util.BitSet;
import java.util.HashSet;
import java.util.Set;

final class ReadingStore {
    static final int DAILY_GOAL = 5;
    static final int XP_PER_PAGE = 10;
    static final int XP_PER_LEVEL = 250;

    record Position(int page, float fraction) {}
    record Stats(int today, int streak, int best, int xp, int distinctPages, int completed, int goals) {
        int level() { return xp / XP_PER_LEVEL + 1; }
    }
    record Reward(boolean newCredit, boolean dailyGoal, boolean finishedBook, boolean newLevel) {}

    private final SharedPreferences prefs;

    ReadingStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    int theme() { return prefs.getInt("theme", 0); }
    boolean bionic() { return prefs.getBoolean("bionic", false); }
    int fontSize() { return prefs.getInt("fontSize", 20); }
    void setTheme(int theme) { prefs.edit().putInt("theme", theme).apply(); }
    void setBionic(boolean enabled) { prefs.edit().putBoolean("bionic", enabled).apply(); }
    void setFontSize(int size) { prefs.edit().putInt("fontSize", size).apply(); }

    Position position(EpubBook book) {
        return new Position(
                Math.max(0, Math.min(book.pageCount - 1, prefs.getInt(book.id + ".page", 0))),
                prefs.getFloat(book.id + ".offset", 0));
    }

    void savePosition(EpubBook book, int page, float offset) {
        prefs.edit().putInt(book.id + ".page", page).putFloat(book.id + ".offset", offset).apply();
    }

    long lastOpened(EpubBook book) {
        return prefs.getLong(book.id + ".opened", 0);
    }

    void opened(EpubBook book) {
        prefs.edit().putLong(book.id + ".opened", System.currentTimeMillis()).apply();
    }

    int readPages(EpubBook book) {
        return readSet(book).cardinality();
    }

    private BitSet readSet(EpubBook book) {
        String serialized = prefs.getString(book.id + ".read", "");
        return BitSet.valueOf(Base64.getDecoder().decode(serialized));
    }

    void includePreviousPages(EpubBook book, int target) {
        if (target <= 0 || target >= book.pageCount) return;
        BitSet read = readSet(book);
        int before = read.cardinality();
        read.set(0, target);
        int added = read.cardinality() - before;
        if (added == 0) return;
        SharedPreferences.Editor changes = prefs.edit()
                .putString(book.id + ".read", Base64.getEncoder().encodeToString(read.toByteArray()))
                .putInt("distinctPages", prefs.getInt("distinctPages", 0) + added);
        if (read.cardinality() == book.pageCount) {
            changes.putInt("completed", prefs.getInt("completed", 0) + 1);
        }
        changes.apply();
    }

    BitSet bookmarks(EpubBook book) {
        String value = prefs.getString(book.id + ".marks", "");
        return BitSet.valueOf(Base64.getDecoder().decode(value));
    }

    void toggleBookmark(EpubBook book, int page) {
        BitSet marks = bookmarks(book);
        marks.flip(page);
        prefs.edit().putString(book.id + ".marks", Base64.getEncoder().encodeToString(marks.toByteArray())).apply();
    }

    void rememberOrigin(EpubBook book, Position position) {
        prefs.edit().putInt(book.id + ".origin", position.page())
                .putFloat(book.id + ".originOffset", position.fraction()).apply();
    }

    Position origin(EpubBook book) {
        return new Position(prefs.getInt(book.id + ".origin", -1), prefs.getFloat(book.id + ".originOffset", 0));
    }

    boolean sans() { return prefs.getBoolean("sans", false); }
    void setSans(boolean enabled) { prefs.edit().putBoolean("sans", enabled).apply(); }
    int spacing() { return prefs.getInt("spacing", 1); }
    void setSpacing(int value) { prefs.edit().putInt("spacing", value).apply(); }
    /** Liga um livro do acervo ao livro importado, para a aba Acervo oferecer "Ler". */
    String catalogBook(String key) { return prefs.getString("catalog." + key, ""); }
    void linkCatalog(String key, String bookId) { prefs.edit().putString("catalog." + key, bookId).apply(); }
    int turnStyle() { return Math.max(0, Math.min(2, prefs.getInt("turnStyle", 0))); }
    void setTurnStyle(int value) { prefs.edit().putInt("turnStyle", value).apply(); }

    Stats stats(LocalDate today) {
        String date = today.toString();
        String last = prefs.getString("lastDate", "");
        int streak = prefs.getInt("streak", 0);
        if (!last.equals(date) && !last.equals(today.minusDays(1).toString())) streak = 0;
        return new Stats(last.equals(date) ? prefs.getStringSet("dailyPages", java.util.Collections.emptySet()).size() : 0,
                streak, prefs.getInt("best", 0), prefs.getInt("xp", 0), prefs.getInt("distinctPages", 0),
                prefs.getInt("completed", 0), prefs.getInt("goals", 0));
    }

    Reward markRead(EpubBook book, int page, LocalDate today) {
        String date = today.toString();
        String last = prefs.getString("lastDate", "");
        boolean sameDate = last.equals(date);
        Set<String> daily = sameDate
                ? new HashSet<>(prefs.getStringSet("dailyPages", java.util.Collections.emptySet()))
                : new HashSet<>();
        boolean credited = daily.add(book.id + "/" + page);
        Stats previous = stats(today);
        SharedPreferences.Editor changes = prefs.edit();
        BitSet read = readSet(book);
        boolean newPage = !read.get(page);
        read.set(page);
        boolean finished = newPage && read.cardinality() == book.pageCount;
        if (newPage) {
            changes.putString(book.id + ".read", Base64.getEncoder().encodeToString(read.toByteArray()));
            changes.putInt("distinctPages", previous.distinctPages() + 1);
            if (finished) changes.putInt("completed", previous.completed() + 1);
        }
        boolean goal = credited && daily.size() == DAILY_GOAL;
        boolean level = false;
        if (credited) {
            int streak = previous.streak() + (sameDate ? 0 : 1);
            int xp = previous.xp() + XP_PER_PAGE;
            level = xp / XP_PER_LEVEL + 1 > previous.level();
            changes.putString("lastDate", date).putStringSet("dailyPages", daily)
                    .putInt("streak", streak).putInt("best", Math.max(streak, previous.best()))
                    .putInt("xp", xp);
            if (goal) changes.putInt("goals", previous.goals() + 1);
        }
        changes.apply();
        return new Reward(credited, goal, finished, level);
    }
}
