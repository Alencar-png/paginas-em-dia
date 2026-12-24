package br.com.paginasemdia;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** O que a aba Acervo mostra; sobrevive à troca de abas enquanto o app está aberto. */
final class CatalogState {
    int source;
    String query = "";
    final List<Catalog.Entry> entries = new ArrayList<>();
    String next = "";
    int total = -1;
    boolean loading;
    boolean loaded;
    String error = "";
    int token;
    final Set<String> downloading = new HashSet<>();

    void reset() {
        loading = false;
        entries.clear();
        next = "";
        total = -1;
        loaded = false;
        error = "";
        token++;
    }
}
