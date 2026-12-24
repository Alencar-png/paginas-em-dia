package br.com.paginasemdia;

import org.jsoup.Jsoup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class BookSearch {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACE = Pattern.compile("[\\s\\u00a0]+");
    record Hit(int page, String snippet, String match) {}
    record Batch(List<Hit> hits, int nextPage) {}

    static String normalize(String text) {
        String plain = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return SPACE.matcher(MARKS.matcher(plain).replaceAll("")).replaceAll(" ").trim();
    }

    static Batch search(EpubBook book, String query, int start) throws IOException {
        String needle = normalize(query);
        List<Hit> hits = new ArrayList<>();
        int page = start;
        while (page < book.pageCount && hits.size() < 30 && !Thread.currentThread().isInterrupted()) {
            String html = new String(Files.readAllBytes(book.pageFile(page).toPath()), StandardCharsets.UTF_8);
            String text = Normalizer.normalize(SPACE.matcher(Jsoup.parseBodyFragment(html).body().text()).replaceAll(" "), Normalizer.Form.NFC);
            int index = normalize(text).indexOf(needle);
            if (index >= 0 && index < text.length()) {
                int left = Math.max(0, index - 38);
                int right = Math.min(text.length(), index + needle.length() + 65);
                String excerpt = (left == 0 ? "" : "…") + text.substring(left, right)
                        + (right == text.length() ? "" : "…");
                hits.add(new Hit(page, excerpt, text.substring(index, Math.min(text.length(), index + needle.length()))));
            }
            page++;
        }
        return new Batch(hits, page);
    }
}
