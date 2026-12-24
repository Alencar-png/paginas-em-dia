package br.com.paginasemdia;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class EpubBook {
    static final String ORIGIN = "https://livro.invalid";
    static final int PAGE_WORDS = 220;
    static final long MIB = 1024L * 1024L;
    static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*(?:[’'\\-][\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*)*");
    static final Pattern ASSET_NAME = Pattern.compile("[0-9]{1,5}\\.(png|jpg|gif|webp|svg|bmp|avif)");
    static final String EMPTY_AUTHOR = "";
    private static final String[] ALLOWED_TAGS = {
            "a", "abbr", "address", "article", "aside", "b", "bdi", "bdo", "blockquote", "br",
            "caption", "cite", "code", "col", "colgroup", "dd", "del", "dfn", "div", "dl", "dt",
            "em", "figcaption", "figure", "footer", "h1", "h2", "h3", "h4", "h5", "h6", "header",
            "hr", "i", "img", "kbd", "li", "main", "mark", "ol", "p", "pre", "q", "rp", "rt", "ruby",
            "s", "samp", "section", "small", "span", "strong", "sub", "sup", "table", "tbody", "td",
            "th", "thead", "tfoot", "time", "tr", "u", "ul", "var", "wbr"
    };
    private static final Set<String> ATOMIC = new HashSet<>(java.util.Arrays.asList("figure", "img", "hr", "br", "wbr", "table", "pre", "ruby"));
    private static final Set<String> BLOCK = new HashSet<>(java.util.Arrays.asList("p", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "blockquote", "dd", "dt", "figure", "table", "pre"));
    private static final Cleaner CLEANER = new Cleaner(new Safelist().addTags(ALLOWED_TAGS)
            .addAttributes(":all", "id", "lang", "dir")
            .addAttributes("a", "href").addAttributes("img", "src", "alt")
            .addAttributes("td", "colspan", "rowspan").addAttributes("th", "colspan", "rowspan", "scope")
            .addAttributes("ol", "start", "reversed").addAttributes("li", "value")
            .addProtocols("a", "href", "https").addProtocols("img", "src", "https"));

    record Chapter(String name, int page) {}
    record Item(String path, String type, String properties) {}
    record Reference(String path, String fragment) {
        String key() { return path + "#" + fragment; }
    }

    final String id;
    final File directory;
    final String title;
    final String author;
    final int pageCount;
    final String cover;
    final List<Chapter> chapters;
    final Map<String, Integer> links;

    EpubBook(String id, File directory, String title, String author, int pageCount, String cover,
            List<Chapter> chapters, Map<String, Integer> links) {
        this.id = id;
        this.directory = directory;
        this.title = title;
        this.author = author;
        this.pageCount = pageCount;
        this.cover = cover;
        this.chapters = chapters;
        this.links = links;
    }

    File pageFile(int index) {
        return new File(new File(directory, "pages"), index + ".html");
    }

    File assetFile(String name) {
        return new File(new File(directory, "images"), name);
    }

    String chapterAt(int index) {
        Chapter current = chapters.get(0);
        for (Chapter chapter : chapters) {
            if (chapter.page() > index) break;
            current = chapter;
        }
        return current.name();
    }

    static EpubBook open(File directory) throws IOException {
        File index = new File(directory, "index");
        try (java.io.DataInputStream input = new java.io.DataInputStream(new BufferedInputStream(Files.newInputStream(index.toPath())))) {
            if (input.readInt() != 1) throw new IOException("Formato de biblioteca inválido.");
            String title = input.readUTF();
            String author = input.readUTF();
            String cover = input.readUTF();
            int pages = input.readInt();
            if (pages < 1 || pages > 20000) throw new IOException("Contagem de páginas inválida.");
            List<Chapter> chapters = new ArrayList<>();
            int chapterCount = input.readInt();
            for (int i = 0; i < chapterCount; i++) chapters.add(new Chapter(input.readUTF(), input.readInt()));
            if (chapters.isEmpty()) throw new IOException("Sumário inválido.");
            Map<String, Integer> links = new HashMap<>();
            int linkCount = input.readInt();
            for (int i = 0; i < linkCount; i++) links.put(input.readUTF(), input.readInt());
            return new EpubBook(directory.getName(), directory, title, author, pages, cover, chapters, links);
        }
    }

    static EpubBook importBook(InputStream source, String displayName, File library, File temp) throws IOException {
        if (!library.isDirectory() && !library.mkdirs()) throw new IOException("Não foi possível criar a biblioteca.");
        File archive = File.createTempFile("epub-", ".tmp", temp);
        File staged = null;
        try {
            MessageDigest hash;
            try {
                hash = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
            try (DigestInputStream input = new DigestInputStream(new BufferedInputStream(source), hash);
                 OutputStream output = new BufferedOutputStream(Files.newOutputStream(archive.toPath()))) {
                copy(input, output, 128 * MIB);
            }
            StringBuilder id = new StringBuilder();
            for (byte b : hash.digest()) id.append(String.format(Locale.ROOT, "%02x", b & 255));
            File destination = new File(library, id.toString());
            if (destination.isDirectory()) return open(destination);

            staged = Files.createTempDirectory(library.toPath(), ".import-").toFile();
            try (ZipFile zip = new ZipFile(archive)) {
                new Importer(zip, staged).unpack(displayName);
            } catch (java.util.zip.ZipException e) {
                throw new IOException("O arquivo EPUB está inválido ou danificado.", e);
            }
            if (!staged.renameTo(destination)) throw new IOException("Não foi possível salvar o livro.");
            return open(destination);
        } finally {
            archive.delete();
            if (staged != null && staged.exists()) deleteTree(staged);
        }
    }

    static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        file.delete();
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[16384];
        long copied = 0;
        int size;
        while ((size = input.read(buffer)) != -1) {
            copied += size;
            if (copied > limit) throw new IOException("O arquivo excede o tamanho aceito pelo leitor.");
            output.write(buffer, 0, size);
        }
        return copied;
    }

    private static Reference resolve(String base, String raw) {
        if (raw.trim().isEmpty() || raw.length() > 1800) return null;
        try {
            URI relative = new URI(raw.trim().replace(" ", "%20"));
            if (relative.isAbsolute() || relative.getRawAuthority() != null) return null;
            URI resolved = new URI(null, null, "/" + base, null).resolve(relative).normalize();
            String path = resolved.getPath();
            if (path == null || !path.startsWith("/") || path.indexOf('\\') >= 0) return null;
            for (String segment : path.split("/")) {
                if (segment.equals("..") || segment.equals(".")) return null;
            }
            String fragment = resolved.getFragment();
            return new Reference(path.substring(1), fragment == null ? "" : fragment);
        } catch (java.net.URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    private static String tag(Element element) {
        String name = element.normalName();
        return name.substring(name.indexOf(':') + 1);
    }

    private static List<Element> elements(Element root, String name) {
        return root.getAllElements().stream().filter(e -> tag(e).equals(name)).collect(java.util.stream.Collectors.toList());
    }

    private static Element first(Element root, String name) {
        return elements(root, name).stream().findFirst().orElse(null);
    }

    private static String attr(Element element, String name) {
        return element == null ? "" : element.attr(name);
    }

    private static String text(Element element, String alternative) {
        if (element == null) return alternative;
        String value = element.text().trim();
        return value.isEmpty() ? alternative : shortLabel(value);
    }

    private static String shortLabel(String value) {
        return value.length() <= 512 ? value : value.substring(0, 511) + "…";
    }

    private static boolean property(String values, String name) {
        return java.util.Arrays.asList(values.split("\\s+")).contains(name);
    }

    static String assetMime(String name) {
        return switch (name.substring(name.lastIndexOf('.') + 1)) {
            case "jpg" -> "image/jpeg";
            case "png" -> "image/png";
            case "svg" -> "image/svg+xml";
            case "webp" -> "image/webp";
            case "gif" -> "image/gif";
            case "bmp" -> "image/bmp";
            case "avif" -> "image/avif";
            default -> "application/octet-stream";
        };
    }

    private static final class Importer {
        final ZipFile zip;
        final File directory;
        final File images;
        final File pages;
        final Map<String, Item> manifest = new LinkedHashMap<>();
        final Map<String, String> mediaTypes = new HashMap<>();
        final Map<String, String> copied = new HashMap<>();
        final Map<String, Integer> links = new LinkedHashMap<>();
        final Map<String, String> navLabels = new LinkedHashMap<>();
        final List<Chapter> chapterStarts = new ArrayList<>();
        int pageCount;
        long resourceBytes;
        long textBytes;

        Importer(ZipFile zip, File directory) throws IOException {
            this.zip = zip;
            this.directory = directory;
            images = new File(directory, "images");
            pages = new File(directory, "pages");
            if (!images.mkdir() || !pages.mkdir()) throw new IOException("Não foi possível criar os arquivos de leitura.");
        }

        void unpack(String displayName) throws IOException {
            if (zip.size() > 12000) throw new IOException("O EPUB contém arquivos demais para este leitor.");
            Document container = parse("META-INF/container.xml", true);
            String packagePath = attr(first(container, "rootfile"), "full-path");
            Reference packageRef = resolve("", packagePath);
            if (packageRef == null) throw new IOException("O EPUB não contém um índice de leitura.");
            Document opf = parse(packageRef.path(), true);
            Element metadata = first(opf, "metadata");
            String fallback = displayName.replaceFirst("(?i)\\.epub$", "").trim();
            String title = text(metadata == null ? null : first(metadata, "title"),
                    fallback.isEmpty() ? "Livro sem título" : shortLabel(fallback));
            String author = text(metadata == null ? null : first(metadata, "creator"), EMPTY_AUTHOR);
            String coverId = "";

            if (metadata != null) {
                for (Element meta : elements(metadata, "meta")) {
                    if (meta.attr("name").equalsIgnoreCase("cover")) coverId = meta.attr("content");
                    if (meta.attr("property").equals("rendition:layout") && meta.text().equals("pre-paginated")) {
                        throw new IOException("Este EPUB usa layout fixo. O leitor aceita livros com texto ajustável.");
                    }
                }
            }
            checkEncryption();

            Element manifestElement = first(opf, "manifest");
            Element spine = first(opf, "spine");
            if (manifestElement == null || spine == null) throw new IOException("A ordem de leitura do EPUB está ausente.");
            String cover = "";
            String navPath = "";
            for (Element element : elements(manifestElement, "item")) {
                Reference reference = resolve(packageRef.path(), element.attr("href"));
                if (reference == null) continue;
                Item item = new Item(reference.path(), element.attr("media-type"), element.attr("properties"));
                manifest.put(element.attr("id"), item);
                mediaTypes.put(item.path(), item.type());
                if (property(item.properties(), "cover-image") || element.attr("id").equals(coverId)) cover = item.path();
                if (property(item.properties(), "nav")) navPath = item.path();
            }
            if (navPath.isEmpty() && manifest.containsKey(spine.attr("toc"))) {
                readNavigation(manifest.get(spine.attr("toc")).path(), true);
            } else if (!navPath.isEmpty()) {
                readNavigation(navPath, false);
            }

            Set<String> visited = new HashSet<>();
            for (Element ref : elements(spine, "itemref")) {
                Item item = manifest.get(ref.attr("idref"));
                if (item == null || !visited.add(item.path())) continue;
                if (item.path().equals(navPath) && "no".equals(ref.attr("linear"))) continue;
                if (!item.type().isEmpty() && !item.type().contains("html") && !item.type().equals("image/svg+xml")) continue;
                if (zip.getEntry(item.path()) == null) continue;
                appendChapter(item);
            }
            if (pageCount == 0) throw new IOException("O EPUB não contém páginas que possam ser abertas.");
            String coverAsset = cover.isEmpty() ? "" : imageAsset(cover);
            writeIndex(title, author, coverAsset);
        }

        private void checkEncryption() throws IOException {
            if (zip.getEntry("META-INF/encryption.xml") == null) return;
            Document encryption = parse("META-INF/encryption.xml", true);
            for (Element method : elements(encryption, "encryptionmethod")) {
                String algorithm = method.attr("Algorithm");
                if (!algorithm.isEmpty() && !algorithm.equals("http://www.idpf.org/2008/embedding")
                        && !algorithm.equals("http://ns.adobe.com/pdf/enc#RC")) {
                    throw new IOException("Este EPUB está protegido por DRM.");
                }
            }
        }

        private Document parse(String path, boolean xml) throws IOException {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null || entry.isDirectory()) throw new IOException("O EPUB está incompleto.");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = zip.getInputStream(entry)) {
                textBytes += copy(input, bytes, 12 * MIB);
            }
            if (textBytes > 80 * MIB) throw new IOException("O EPUB excede o tamanho de texto aceito pelo leitor.");
            try (InputStream input = new java.io.ByteArrayInputStream(bytes.toByteArray())) {
                return Jsoup.parse(input, null, "", xml ? Parser.xmlParser() : Parser.htmlParser());
            }
        }

        private void readNavigation(String path, boolean ncx) throws IOException {
            if (zip.getEntry(path) == null) return;
            Document navigation = parse(path, ncx);
            if (ncx) {
                for (Element point : elements(navigation, "navpoint")) {
                    Element content = point.children().stream().filter(e -> tag(e).equals("content")).findFirst().orElse(null);
                    Element label = point.children().stream().filter(e -> tag(e).equals("navlabel")).findFirst().orElse(null);
                    addNavLabel(path, attr(content, "src"), text(label, ""));
                }
            } else {
                Element toc = navigation.select("nav").stream()
                        .filter(e -> property(e.attr("epub:type"), "toc") || property(e.attr("role"), "doc-toc"))
                        .findFirst().orElse(navigation.selectFirst("nav"));
                if (toc != null) {
                    for (Element link : toc.select("a[href]")) addNavLabel(path, link.attr("href"), text(link, ""));
                }
            }
        }

        private void addNavLabel(String path, String href, String label) {
            Reference reference = resolve(path, href);
            if (reference != null && !label.isEmpty()) navLabels.putIfAbsent(reference.key(), label);
        }

        private void appendChapter(Item item) throws IOException {
            int start = pageCount;
            String rootKey = item.path() + "#";
            links.put(rootKey, start);
            if (item.type().equals("image/svg+xml")) {
                String asset = imageAsset(item.path());
                if (asset.isEmpty()) return;
                Document standalone = Document.createShell("");
                standalone.body().appendElement("img").attr("src", ORIGIN + "/assets/" + asset).attr("alt", "Ilustração");
                new Paginator(item.path()).paginate(standalone.body());
                chapterStarts.add(new Chapter(navLabels.getOrDefault(rootKey, "Ilustração"), start));
                return;
            }

            Document raw = parse(item.path(), false);
            raw.select("script,style,template,object,iframe,frame,video,audio,canvas,form").remove();
            for (Element svg : raw.select("svg")) {
                Element nested = svg.selectFirst("image");
                String href = attr(nested, "href");
                if (href.isEmpty()) href = attr(nested, "xlink:href");
                if (!href.isEmpty()) svg.replaceWith(new Element("img").attr("src", href).attr("alt", "Ilustração"));
                else svg.remove();
            }
            for (Element image : raw.select("img")) {
                Reference reference = resolve(item.path(), image.attr("src"));
                String asset = reference == null ? "" : imageAsset(reference.path());
                if (asset.isEmpty()) {
                    if (image.attr("alt").trim().isEmpty()) image.remove();
                    else image.replaceWith(new TextNode(image.attr("alt")));
                } else {
                    image.attr("src", ORIGIN + "/assets/" + asset);
                }
            }
            for (Element link : raw.select("a[href]")) {
                Reference reference = resolve(item.path(), link.attr("href"));
                if (reference == null) link.removeAttr("href");
                else link.attr("href", ORIGIN + "/jump?ref=" + URLEncoder.encode(reference.key(), "UTF-8"));
            }

            Document safe = CLEANER.clean(raw);
            String heading = text(safe.selectFirst("h1,h2,h3,h4,h5,h6"), "");
            String documentTitle = shortLabel(raw.title());
            String label = navLabels.get(rootKey);
            if (label == null) label = heading.isEmpty() ? documentTitle : heading;
            if (label.isEmpty()) label = "Capítulo " + (chapterStarts.size() + 1);
            new Paginator(item.path()).paginate(safe.body());
            if (pageCount == start) {
                links.remove(rootKey);
                return;
            }
            chapterStarts.add(new Chapter(label, start));
        }

        private String imageAsset(String path) throws IOException {
            if (copied.containsKey(path)) return copied.get(path);
            String type = mediaTypes.getOrDefault(path, "");
            String extension = switch (type) {
                case "image/jpeg", "image/jpg" -> "jpg";
                case "image/png" -> "png";
                case "image/gif" -> "gif";
                case "image/webp" -> "webp";
                case "image/svg+xml" -> "svg";
                case "image/bmp" -> "bmp";
                case "image/avif" -> "avif";
                default -> path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT).replace("jpeg", "jpg");
            };
            ZipEntry entry = zip.getEntry(path);
            String asset = (copied.size() + 1) + "." + extension;
            if (!ASSET_NAME.matcher(asset).matches() || entry == null || entry.isDirectory()) return "";
            if (entry.getSize() > 18 * MIB || resourceBytes + Math.max(0, entry.getSize()) > 140 * MIB) return "";
            File output = new File(images, asset);
            try (InputStream input = zip.getInputStream(entry);
                 OutputStream destination = new BufferedOutputStream(Files.newOutputStream(output.toPath()))) {
                resourceBytes += copy(input, destination, Math.min(18 * MIB, 140 * MIB - resourceBytes));
            }
            copied.put(path, asset);
            return asset;
        }

        private void writeIndex(String title, String author, String cover) throws IOException {
            Map<Integer, Chapter> toc = new java.util.TreeMap<>();
            for (Chapter chapter : chapterStarts) toc.put(chapter.page(), chapter);
            Set<Integer> named = new HashSet<>();
            for (Map.Entry<String, String> label : navLabels.entrySet()) {
                Integer page = links.get(label.getKey());
                if (page != null && page < pageCount && named.add(page)) {
                    toc.put(page, new Chapter(label.getValue(), page));
                }
            }
            try (java.io.DataOutputStream output = new java.io.DataOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(new File(directory, "index").toPath())))) {
                output.writeInt(1);
                output.writeUTF(title);
                output.writeUTF(author);
                output.writeUTF(cover);
                output.writeInt(pageCount);
                output.writeInt(toc.size());
                for (Chapter chapter : toc.values()) {
                    output.writeUTF(chapter.name());
                    output.writeInt(chapter.page());
                }
                output.writeInt(links.size());
                for (Map.Entry<String, Integer> link : links.entrySet()) {
                    output.writeUTF(link.getKey());
                    output.writeInt(Math.min(link.getValue(), pageCount - 1));
                }
            }
        }

        private final class Paginator {
            final String path;
            final List<Element> parents = new ArrayList<>();
            final Map<Element, Element> wrappers = new IdentityHashMap<>();
            Element page;
            int weight;
            boolean visible;

            Paginator(String path) {
                this.path = path;
                reset();
            }

            void paginate(Element body) throws IOException {
                for (Node node : body.childNodes()) add(node);
                flush();
            }

            void reset() {
                Document document = Document.createShell("");
                document.outputSettings().prettyPrint(false);
                page = document.body();
                weight = 0;
                visible = false;
                wrappers.clear();
            }

            void flush() throws IOException {
                if (!visible) return;
                if (pageCount >= 20000) throw new IOException("O EPUB contém páginas demais para este leitor.");
                File output = new File(pages, pageCount + ".html");
                Files.write(output.toPath(), page.html().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                pageCount++;
                reset();
            }

            Element target() {
                Element result = page;
                for (Element source : parents) {
                    Element copy = wrappers.get(source);
                    if (copy == null) {
                        copy = new Element(source.tagName());
                        copy.attributes().addAll(source.attributes());
                        result.appendChild(copy);
                        wrappers.put(source, copy);
                    }
                    result = copy;
                }
                return result;
            }

            void add(Node node) throws IOException {
                if (node instanceof TextNode textNode) {
                    addText(textNode.getWholeText());
                    return;
                }
                if (!(node instanceof Element element)) return;
                String name = element.normalName();
                if (ATOMIC.contains(name)) {
                    int size = switch (name) {
                        case "img" -> 120;
                        case "figure" -> element.selectFirst("img") == null ? wordCount(element.text()) : 135;
                        case "br", "hr", "wbr", "ruby" -> 0;
                        default -> Math.min(PAGE_WORDS, wordCount(element.text()));
                    };
                    if (weight > 0 && size > 0 && weight + size > PAGE_WORDS) flush();
                    mark(element);
                    for (Element anchor : element.select("[id]")) mark(anchor);
                    target().appendChild(element.clone());
                    weight += size;
                    visible |= size > 0 || !element.text().trim().isEmpty();
                    return;
                }

                if (BLOCK.contains(name) && weight >= (name.matches("h[1-6]") ? 150 : 180)) flush();
                if (weight >= PAGE_WORDS && !element.text().trim().isEmpty()) flush();
                mark(element);
                parents.add(element);
                for (Node child : element.childNodes()) add(child);
                parents.remove(parents.size() - 1);
            }

            void mark(Element element) {
                String id = element.id();
                if (!id.trim().isEmpty() && id.length() < 1024) links.putIfAbsent(path + "#" + id, pageCount);
            }

            void addText(String value) throws IOException {
                Matcher words = WORD.matcher(value);
                int start = 0;
                while (words.find()) {
                    if (weight >= PAGE_WORDS) {
                        if (words.start() > start) {
                            target().appendChild(new TextNode(value.substring(start, words.start())));
                        }
                        flush();
                        start = words.start();
                    }
                    weight++;
                    visible = true;
                }
                if (start < value.length()) {
                    String tail = value.substring(start);
                    target().appendChild(new TextNode(tail));
                    visible |= !tail.trim().isEmpty();
                }
            }

            int wordCount(String value) {
                Matcher matcher = WORD.matcher(value);
                int count = 0;
                while (matcher.find()) count++;
                return count;
            }
        }
    }
}
