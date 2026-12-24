package br.com.paginasemdia;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/** Acesso HTTPS somente aos hosts do acervo, com limites de tempo e de tamanho. */
final class Net {
    static final String USER_AGENT = "PaginasEmDia/2.1 (+https://github.com/Alencar-png/paginas-em-dia)";
    private static final int MAX_REDIRECTS = 5;

    private Net() {}

    /** Hosts dos quais o app aceita listar e baixar livros e capas. */
    static final Set<String> HOSTS = new java.util.HashSet<>(java.util.Arrays.asList(
            "www.gutenberg.org", "gutenberg.org", "pt.wikisource.org", "ws-export.wmcloud.org"));

    static boolean allowed(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            return "https".equals(uri.getScheme()) && host != null && HOSTS.contains(host.toLowerCase(Locale.ROOT));
        } catch (Exception e) {
            return false;
        }
    }

    static String text(String url, int maxBytes) throws IOException {
        try (InputStream input = open(url, maxBytes)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int n;
            while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    /**
     * Abre a URL seguindo redirecionamentos à mão, para que cada salto também passe pela lista
     * de hosts permitidos. O fluxo devolvido falha se passar de {@code maxBytes}.
     */
    static InputStream open(String url, long maxBytes) throws IOException {
        String current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!allowed(current)) throw new IOException("Endereço fora do acervo.");
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            // O ws-export gera o EPUB na hora; livros longos podem levar mais de um minuto.
            connection.setReadTimeout(120000);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept-Encoding", "identity");
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) throw new IOException("Redirecionamento sem destino.");
                current = URI.create(current).resolve(location).toString();
                continue;
            }
            if (status != 200) {
                connection.disconnect();
                throw new IOException(status == 404 ? "O livro não está mais disponível." : "O acervo respondeu com erro " + status + ".");
            }
            long declared = connection.getContentLengthLong();
            if (declared > maxBytes) {
                connection.disconnect();
                throw new IOException("O arquivo é grande demais.");
            }
            return new Limited(connection, maxBytes);
        }
        throw new IOException("Redirecionamentos demais.");
    }

    private static final class Limited extends FilterInputStream {
        private final HttpURLConnection connection;
        private final long limit;
        private long count;

        Limited(HttpURLConnection connection, long limit) throws IOException {
            super(connection.getInputStream());
            this.connection = connection;
            this.limit = limit;
        }

        @Override public int read() throws IOException {
            int b = super.read();
            if (b >= 0) grow(1);
            return b;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n > 0) grow(n);
            return n;
        }

        private void grow(long n) throws IOException {
            count += n;
            if (count > limit) throw new IOException("O arquivo é grande demais.");
        }

        @Override public void close() throws IOException {
            try {
                super.close();
            } finally {
                connection.disconnect();
            }
        }
    }
}
