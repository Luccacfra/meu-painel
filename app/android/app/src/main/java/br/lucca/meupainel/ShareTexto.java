package br.lucca.meupainel;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// partes sem Android do compartilhamento: montar o texto do OCR e a URL do painel
final class ShareTexto {

    static final String URL_PADRAO = "https://luccacfra.github.io/meu-painel/";
    static final int MAX_TEXTO = 4000;

    private ShareTexto() {}

    // uma linha reconhecida e sua caixa na imagem
    static final class Linha {
        final String texto;
        final int esq, topo, base;

        Linha(String texto, int esq, int topo, int base) {
            this.texto = texto;
            this.esq = esq;
            this.topo = topo;
            this.base = Math.max(base, topo + 1);
        }

        int meio() { return (topo + base) / 2; }
        int altura() { return base - topo; }
    }

    // junta pedaços da mesma altura (rótulo à esquerda, valor à direita) numa linha "Rótulo: valor"
    static String juntar(List<Linha> linhas) {
        List<Linha> ls = new ArrayList<>();
        for (Linha l : linhas) if (l != null && l.texto != null && !l.texto.trim().isEmpty()) ls.add(l);
        Collections.sort(ls, (a, b) -> a.meio() != b.meio() ? Integer.compare(a.meio(), b.meio()) : Integer.compare(a.esq, b.esq));
        List<List<Linha>> filas = new ArrayList<>();
        List<Linha> fila = null;
        int fTopo = 0, fBase = 0;
        for (Linha l : ls) {
            int sobre = fila == null ? 0 : Math.min(fBase, l.base) - Math.max(fTopo, l.topo);
            if (fila != null && sobre * 2 >= Math.min(fBase - fTopo, l.altura())) {
                fila.add(l);
                fTopo = Math.min(fTopo, l.topo);
                fBase = Math.max(fBase, l.base);
            } else {
                fila = new ArrayList<>();
                fila.add(l);
                filas.add(fila);
                fTopo = l.topo;
                fBase = l.base;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (List<Linha> f : filas) {
            Collections.sort(f, (a, b) -> Integer.compare(a.esq, b.esq));
            StringBuilder ln = new StringBuilder();
            for (Linha l : f) {
                String t = l.texto.trim();
                if (ln.length() > 0) ln.append(ln.charAt(ln.length() - 1) == ':' ? " " : ": ");
                ln.append(t);
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(ln);
        }
        return sb.toString();
    }

    static String url(String base, String titulo, String texto, boolean erroOcr) {
        if (base == null || base.isEmpty()) base = URL_PADRAO;
        int q = base.indexOf('?');
        if (q >= 0) base = base.substring(0, q);
        int h = base.indexOf('#');
        if (h >= 0) base = base.substring(0, h);
        String t = texto == null ? "" : texto.trim();
        if (t.length() > MAX_TEXTO) t = t.substring(0, MAX_TEXTO);
        String ti = titulo == null || titulo.trim().isEmpty() ? "Comprovante" : titulo.trim();
        String u = base + "?title=" + enc(ti) + "&text=" + enc(t);
        return erroOcr ? u + "&erro=ocr" : u;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }
}
