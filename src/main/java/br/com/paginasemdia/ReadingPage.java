package br.com.paginasemdia;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeFilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;

final class ReadingPage {
    private ReadingPage() {}

    static String html(String fragment, int paper, int ink, int accent, int line, int fontSize, boolean bionic, boolean sans, int spacing) {
        String body = bionic ? highlight(fragment) : fragment;
        String family = sans ? "sans-serif" : "Georgia, 'Noto Serif', serif";
        String leading = spacing == 0 ? "1.4" : spacing == 2 ? "1.95" : "1.65";
        String css = String.format(Locale.ROOT, """
                :root { color-scheme: %s; --pad: max(clamp(20px, 5.4vw, 52px), calc((100vw - 700px) / 2)); }
                *, *::before, *::after { box-sizing: border-box; }
                html { height: 100%%; overflow: hidden; background: %s; color: %s; }
                body { margin: 0; width: 100vw; height: 100vh; padding: 22px 0 26px;
                       column-width: 100vw; column-count: 1; column-gap: 0; column-fill: auto;
                       font: %dpx/%s %s; word-wrap: break-word; overflow-wrap: anywhere;
                       -webkit-text-size-adjust: 100%%; }
                p, ul, ol, dl, pre { margin: 0 0 .95em; orphans: 2; widows: 2; }
                h1, h2, h3, h4, h5, h6 { margin: .35em 0 .65em; line-height: 1.23; break-after: avoid; }
                h1 { font-size: 1.58em; } h2 { font-size: 1.32em; } h3 { font-size: 1.16em; }
                h4, h5, h6 { font-size: 1em; }
                .folha { padding: 0 var(--pad); }
                .folha > :first-child { margin-top: 0; }
                .bi { font-weight: bold; font-weight: 750; }
                a[href] { color: %s; text-underline-offset: .16em; }
                img { display: block; max-width: 100%%; max-height: calc(100vh - 80px); height: auto; margin: .55em auto;
                      object-fit: contain; break-inside: avoid; }
                figure { margin: 0 0 1.1em; break-inside: avoid; }
                figcaption { font-size: .82em; line-height: 1.45; text-align: center; }
                blockquote { margin: 0 0 .95em; padding-inline-start: .8em; border-inline-start: 2px solid %s; }
                hr { border: 0; border-top: 1px solid %s; margin: 1.4em 0; }
                table { max-width: 100%%; border-collapse: collapse; margin: .55em 0; font-size: .82em; }
                td, th { padding: .3em; border: 1px solid %s; } tr { break-inside: avoid; }
                pre { white-space: pre-wrap; overflow-wrap: anywhere; } code { font-size: .85em; }
                mark { background: #e9bc81; color: #30231b; }
                """, isDark(paper) ? "dark" : "light", hex(paper), hex(ink), fontSize, leading, family,
                hex(accent), hex(line), hex(line), hex(line));

        return """
                <!doctype html><html lang="pt-BR"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <meta http-equiv="Content-Security-Policy"
                 content="default-src 'none'; img-src https://livro.invalid; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
                <style>""" + css + "</style></head><body><div class=\"folha\">" + body + "</div></body></html>";
    }

    private static boolean isDark(int color) {
        return ((color >> 16) & 255) + ((color >> 8) & 255) + (color & 255) < 290;
    }

    private static String hex(int color) {
        return String.format(Locale.ROOT, "#%06x", color & 0xffffff);
    }

    static String highlight(String fragment) {
        Document document = Jsoup.parseBodyFragment(fragment);
        document.outputSettings().prettyPrint(false);
        List<TextNode> nodes = new ArrayList<>();
        document.body().filter((node, depth) -> {
            if (node instanceof Element element && (element.normalName().equals("pre")
                    || element.normalName().equals("code") || element.normalName().equals("rt"))) {
                return NodeFilter.FilterResult.SKIP_ENTIRELY;
            }
            if (node instanceof TextNode text) nodes.add(text);
            return NodeFilter.FilterResult.CONTINUE;
        });
        for (TextNode node : nodes) {
            String text = node.getWholeText();
            Matcher words = EpubBook.WORD.matcher(text);
            int cursor = 0;
            while (words.find()) {
                String word = words.group();
                int letters = word.codePointCount(0, word.length());
                if (letters < 2 || !word.codePoints().anyMatch(Character::isLetter)) continue;
                int prefix = word.offsetByCodePoints(0, (letters + 1) / 2);
                while (prefix < word.length() && isMark(word.codePointAt(prefix))) {
                    prefix += Character.charCount(word.codePointAt(prefix));
                }
                if (words.start() > cursor) node.before(new TextNode(text.substring(cursor, words.start())));
                node.before(new Element("span").addClass("bi").text(word.substring(0, prefix)));
                cursor = words.start() + prefix;
            }
            if (cursor > 0) {
                node.before(new TextNode(text.substring(cursor)));
                node.remove();
            }
        }
        return document.body().html();
    }

    private static boolean isMark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }
}
