package br.com.paginasemdia;

import android.content.SharedPreferences;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

public class ReaderVerify {
    public static void main(String[] args) throws Exception {
        File fixture = new File(args[0]);
        File scratch = Files.createTempDirectory(fixture.toPath(), "verify-").toFile();
        File library = new File(scratch, "library");
        try {
            verify(fixture, scratch, library);
        } finally {
            EpubBook.deleteTree(scratch);
        }
    }

    private static void verify(File fixture, File scratch, File library) throws Exception {
        EpubBook first = importBook(fixture, "Caderno.epub", scratch, library);
        check(first.title.equals("Caderno de viagens") && first.author.equals("Ana Ribeiro"), "Metadados EPUB 3");
        check(first.pageCount == 14 && first.chapters.size() == 3, "Paginação e sumário EPUB 3");
        check(first.links.get("Livro/texto/capitulo2.xhtml#ponte") == first.chapters.get(1).page(), "Âncora interna preservada");
        check(first.assetFile(first.cover).isFile(), "Capa extraída");
        String opening = new String(Files.readAllBytes(first.pageFile(0).toPath()), StandardCharsets.UTF_8);
        check(opening.contains("Ir até a ponte") && opening.contains("https://livro.invalid/jump") && !opening.contains("INTRUSO"), "HTML sanitizado");
        check(!opening.contains("example.com") && opening.contains("/assets/"), "Ilustração local e links externos desativados");
        String bionic = ReadingPage.highlight("<p>Estação, café e <em>viagem</em>.</p><pre>código</pre>");
        check(bionic.contains("<span class=\"bi\">Esta</span>ção") && bionic.contains("<span class=\"bi\">ca</span>fé")
                && bionic.contains("<pre>código</pre>"), "Realce biónico preserva acentos e marcação");
        check(first.id.equals(importBook(fixture, "Caderno.epub", scratch, library).id), "Reimportação mantém a identidade");
        EpubBook second = importBook(fixture, "Caderno-2.epub", scratch, library);
        check(second.title.endsWith("EPUB 2") && second.chapters.get(0).name().equals("Na estação"), "Metadados e NCX EPUB 2");
        reject(fixture, "Fixo.epub", "layout fixo", scratch, library);
        reject(fixture, "Invalido.epub", "danificado", scratch, library);

        ReadingStore store = new ReadingStore(memoryPreferences());
        store.toggleBookmark(first, 3);
        check(store.bookmarks(first).get(3) && store.bookmarks(second).isEmpty(), "Marcadores por livro");
        store.toggleBookmark(first, 3);
        check(store.bookmarks(first).isEmpty(), "Remoção de marcador");
        store.rememberOrigin(first, new ReadingStore.Position(8, .7f));
        check(store.origin(first).page() == 8 && store.origin(first).fraction() == .7f, "Origem do salto");
        check(BookSearch.search(first, "ESTACAO", 0).hits().get(0).page() == 0, "Busca com acentos");
        check(BookSearch.search(first, "Inexistentez", 0).hits().isEmpty(), "Sem resultados");
        EpubBook longBook = importBook(fixture, "Longo.epub", scratch, library);
        System.out.println(longBook.title + " - " + longBook.pageCount + " páginas e " + longBook.chapters.size() + " capítulos");
        check(longBook.pageCount > 150, "Navegação longa");
        BookSearch.Batch firstBatch = BookSearch.search(longBook, "de", 0);
        check(firstBatch.hits().size() == 30 && firstBatch.nextPage() < longBook.pageCount, "Resultados paginados");
        check(BookSearch.search(longBook, "de", firstBatch.nextPage()).hits().get(0).page() >= firstBatch.nextPage(),
                "Segunda página de resultados");
        LocalDate today = LocalDate.of(2026, 12, 17);
        for (int page = 0; page < 5; page++) check(store.markRead(first, page, today).dailyGoal() == (page == 4), "Meta reconhecida uma vez");
        check(!store.markRead(first, 0, today).newCredit(), "Sem XP duplicado no mesmo dia");
        check(store.stats(today).xp() == 50 && store.stats(today).streak() == 1 && store.stats(today).goals() == 1, "Meta, XP e 1 dia de sequência");
        check(store.markRead(first, 0, today.plusDays(1)).newCredit(), "Releitura no dia seguinte vale XP");
        store.markRead(second, 1, today.plusDays(2));
        check(store.stats(today.plusDays(2)).streak() == 3 && store.readPages(first) == 5, "Sequência de 3 dias e progresso único");
        check(store.stats(today.plusDays(4)).streak() == 0 && store.stats(today.plusDays(4)).best() == 3, "Falha na sequência preserva o recorde");
        for (int page = 5; page < first.pageCount; page++) {
            check(store.markRead(first, page, today.plusDays(4)).finishedBook() == (page == first.pageCount - 1),
                    "Conclusão exige todas as páginas");
        }
        check(store.stats(today.plusDays(4)).completed() == 1, "Medalha do primeiro livro");
        store.savePosition(first, 7, .42f);
        check(store.position(first).page() == 7 && store.position(first).fraction() == .42f, "Retomada preserva página e posição");
        check(store.position(second).page() == 0, "Posições independentes por livro");
        ReadingStore recovered = new ReadingStore(memoryPreferences());
        recovered.includePreviousPages(longBook, 149);
        recovered.includePreviousPages(longBook, 120);
        check(recovered.readPages(longBook) == 149 && recovered.stats(today).distinctPages() == 149, "Páginas já lidas");
        check(recovered.stats(today).xp() == 0 && recovered.stats(today).today() == 0, "Sem XP retroativo");
        recovered.markRead(longBook, 149, today);
        check(recovered.stats(today).today() == 1 && recovered.readPages(longBook) == 150, "Nova página após salto");
        System.out.println("Verificações por EPUB, posição, metas, sequência e medalhas aprovadas.");
    }

    private static SharedPreferences memoryPreferences() {
        Map<String, Object> values = new HashMap<>();
        return (SharedPreferences) Proxy.newProxyInstance(ReaderVerify.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (method.getName().startsWith("get")) return values.getOrDefault((String) args[0], args[1]);
                    if (!method.getName().equals("edit")) throw new UnsupportedOperationException(method.getName());
                    Map<String, Object> pending = new HashMap<>();
                    return Proxy.newProxyInstance(ReaderVerify.class.getClassLoader(),
                            new Class<?>[]{SharedPreferences.Editor.class}, (editor, setter, entry) -> {
                                if (setter.getName().equals("apply")) {
                                    values.putAll(pending);
                                    return null;
                                }
                                pending.put((String) entry[0], entry[1]);
                                return editor;
                            });
                });
    }

    private static EpubBook importBook(File fixtures, String name, File scratch, File library) throws IOException {
        try (var input = Files.newInputStream(new File(fixtures, name).toPath())) {
            return EpubBook.importBook(input, name, library, scratch);
        }
    }

    private static void reject(File fixture, String name, String message, File scratch, File library) throws Exception {
        try {
            importBook(fixture, name, scratch, library);
        } catch (IOException e) {
            check(e.getMessage().contains(message), "Mensagem para " + name);
            return;
        }
        throw new AssertionError("Arquivo inválido aceito: " + name);
    }

    private static void check(boolean predicate, String test) {
        if (!predicate) throw new AssertionError(test);
    }
}
