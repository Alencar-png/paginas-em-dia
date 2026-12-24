package br.com.paginasemdia;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fontes do Acervo. O Project Gutenberg é lido pelo catálogo OPDS oficial (o mesmo que alimenta
 * o Gutendex, projeto aberto no GitHub). As obras brasileiras vêm da Wikisource em português,
 * convertidas em EPUB pelo ws-export, ferramenta da Wikimedia também mantida no GitHub.
 */
final class Catalog {
    record Entry(String key, String title, String author, String language, String cover, String epub,
                 String summary, int downloads, String credit) {}

    record Page(List<Entry> entries, String next, int total) {}

    interface Source {
        String label();
        String description();
        String url(String query);
        Page parse(String body, String requestUrl);
    }

    static final String GUTENBERG = "https://www.gutenberg.org";
    private static final Pattern GUTENBERG_ID = Pattern.compile("/ebooks/(\\d{1,7})\\.opds$");
    private static final Pattern DOWNLOADS = Pattern.compile("^(\\d{1,9}) downloads?$");
    private static final Pattern LANGUAGE_SUFFIX = Pattern.compile("\\s*\\(([A-Za-z ,]+)\\)\\s*$");
    private static final Map<String, String> LANGUAGES = new HashMap<>();

    static {
        String[][] names = {{"Portuguese", "Português"}, {"English", "Inglês"}, {"French", "Francês"},
                {"Spanish", "Espanhol"}, {"German", "Alemão"}, {"Italian", "Italiano"}, {"Latin", "Latim"},
                {"Dutch", "Holandês"}, {"Finnish", "Finlandês"}, {"Chinese", "Chinês"}, {"Greek", "Grego"},
                {"Russian", "Russo"}, {"Swedish", "Sueco"}, {"Danish", "Dinamarquês"}, {"Esperanto", "Esperanto"},
                {"Catalan", "Catalão"}, {"Galician", "Galego"}, {"Japanese", "Japonês"}, {"Polish", "Polonês"}};
        for (String[] pair : names) LANGUAGES.put(pair[0], pair[1]);
    }

    static final Source[] SOURCES = {
            new GutenbergSource("Em português", "Project Gutenberg: clássicos em português, dos mais lidos aos raros.", "l.pt"),
            new WikisourceSource(),
            new GutenbergSource("Mais lidos no mundo", "Project Gutenberg: os livros mais baixados, em vários idiomas.", ""),
    };

    private Catalog() {}

    static String languageName(String language) {
        return language == null ? "" : language;
    }

    static String encode(String text) {
        try {
            return URLEncoder.encode(text, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static final class GutenbergSource implements Source {
        private final String label;
        private final String description;
        private final String filter;

        GutenbergSource(String label, String description, String filter) {
            this.label = label;
            this.description = description;
            this.filter = filter;
        }

        @Override public String label() { return label; }
        @Override public String description() { return description; }

        @Override public String url(String query) {
            String term = (query.trim() + " " + filter).trim();
            String base = GUTENBERG + "/ebooks/search.opds/";
            if (query.trim().isEmpty()) {
                return term.isEmpty() ? base + "?sort_order=downloads" : base + "?query=" + encode(term) + "&sort_order=downloads";
            }
            return base + "?query=" + encode(term);
        }

        @Override public Page parse(String body, String requestUrl) {
            Document feed = Jsoup.parse(body, "", Parser.xmlParser());
            List<Entry> entries = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (Element entry : feed.select("entry")) {
                Element id = entry.selectFirst("id");
                if (id == null) continue;
                Matcher number = GUTENBERG_ID.matcher(id.text().trim());
                if (!number.find() || !seen.add(number.group(1))) continue;
                String book = number.group(1);
                String title = text(entry, "title");
                String language = "";
                Matcher suffix = LANGUAGE_SUFFIX.matcher(title);
                if (suffix.find()) {
                    String names = suffix.group(1).trim();
                    title = title.substring(0, suffix.start()).trim();
                    String first = names.split(",")[0].trim();
                    language = LANGUAGES.getOrDefault(first, first);
                }
                if (title.isEmpty()) continue;
                // Sem autor, o Gutenberg põe a contagem de downloads no lugar dele.
                String author = text(entry, "content");
                int downloads = 0;
                Matcher count = DOWNLOADS.matcher(author);
                if (count.matches()) {
                    downloads = Integer.parseInt(count.group(1));
                    author = "";
                }
                entries.add(new Entry("gutenberg:" + book, title, author, language,
                        GUTENBERG + "/cache/epub/" + book + "/pg" + book + ".cover.medium.jpg",
                        GUTENBERG + "/ebooks/" + book + ".epub3.images", "", downloads, "Project Gutenberg"));
            }
            String next = "";
            for (Element link : feed.select("link[rel=next]")) {
                String href = resolve(requestUrl, link.attr("href"));
                if (Net.allowed(href)) next = href;
            }
            return new Page(entries, next, -1);
        }
    }

    static final class WikisourceSource implements Source {
        private static final String API = "https://pt.wikisource.org/w/api.php?format=json&formatversion=2&action=query";
        private static final String CATEGORY = "Categoria:Romances_brasileiros";
        private static final Pattern AUTHOR = Pattern.compile("\\bpor ([A-ZÀ-Ý][\\p{L}.'’ -]{2,60}?)(?=\\s*\\d|\\s+[A-ZÀ-Ý]{2,}|$)");

        @Override public String label() { return "Wikisource Brasil"; }
        @Override public String description() {
            return "Wikisource em português: romances brasileiros e outras obras, convertidos em EPUB na hora.";
        }

        @Override public String url(String query) {
            if (query.trim().isEmpty()) {
                return API + "&list=categorymembers&cmnamespace=0&cmlimit=40&cmtitle=" + encode(CATEGORY);
            }
            return API + "&list=search&srnamespace=0&srlimit=40&srprop=snippet&srsearch=" + encode(query.trim());
        }

        @Override public Page parse(String body, String requestUrl) {
            Map<String, Object> root = Json.object(Json.parse(body));
            Map<String, Object> query = Json.object(root.get("query"));
            boolean search = query.containsKey("search");
            List<Entry> entries = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (Object item : Json.array(query.get(search ? "search" : "categorymembers"))) {
                Map<String, Object> page = Json.object(item);
                String title = Json.string(page.get("title")).trim();
                // Capítulos soltos ("Iracema/VIII") e páginas de desambiguação ficam de fora.
                if (title.isEmpty() || title.contains("/") || title.contains("(desambiguação)") || !seen.add(title)) continue;
                String author = "";
                if (search) {
                    String snippet = Jsoup.parse(Json.string(page.get("snippet"))).text();
                    Matcher by = AUTHOR.matcher(snippet);
                    if (by.find()) author = by.group(1).trim();
                }
                String name = title.replace(' ', '_');
                entries.add(new Entry("wikisource:" + name, title, author, "Português", "",
                        "https://ws-export.wmcloud.org/?format=epub-3&lang=pt&page=" + encode(name),
                        "", 0, "Wikisource em português, convertido pelo ws-export"));
            }
            Map<String, Object> more = Json.object(root.get("continue"));
            String next = "";
            String key = search ? "sroffset" : "cmcontinue";
            Object token = more.get(key);
            if (token != null) {
                String value = token instanceof Double number ? String.valueOf(number.intValue()) : Json.string(token);
                if (!value.isEmpty()) next = stripParam(requestUrl, key) + "&" + key + "=" + encode(value);
            }
            return new Page(entries, next, -1);
        }
    }

    private static String text(Element parent, String selector) {
        Element found = parent.selectFirst(selector);
        return found == null ? "" : found.text().trim();
    }

    static String resolve(String base, String href) {
        try {
            return URI.create(base).resolve(href.trim()).toString();
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static String stripParam(String url, String name) {
        return url.replaceAll("&" + Pattern.quote(name) + "=[^&]*", "");
    }

    static String safeFileName(String title) {
        String clean = title.replaceAll("[^\\p{L}\\p{N} ._-]", "").trim();
        if (clean.isEmpty()) clean = "Livro";
        return (clean.length() > 60 ? clean.substring(0, 60) : clean) + ".epub";
    }
}
