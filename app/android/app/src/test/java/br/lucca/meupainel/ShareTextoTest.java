package br.lucca.meupainel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import java.util.Arrays;
import org.junit.Test;

public class ShareTextoTest {

    private static ShareTexto.Linha l(String t, int x, int y) {
        return new ShareTexto.Linha(t, x, y, y + 40);
    }

    @Test
    public void juntaRotuloEValorNaMesmaAltura() {
        // ML Kit costuma devolver a coluna de rótulos e a de valores em blocos separados
        String t = ShareTexto.juntar(Arrays.asList(
            l("Comprovante de transferência", 40, 10),
            l("Valor", 40, 100), l("Para", 40, 200), l("Data", 40, 300),
            l("R$ 25,00", 600, 104), l("Padaria Pão Quente", 520, 196), l("23/12/2026", 580, 302)));
        assertEquals("Comprovante de transferência\nValor: R$ 25,00\nPara: Padaria Pão Quente\nData: 23/12/2026", t);
    }

    @Test
    public void mantemLinhasEmpilhadasEDoisPontos() {
        String t = ShareTexto.juntar(Arrays.asList(l("Valor:", 40, 100), l("R$ 10,00", 300, 100), l("Para", 40, 160), l("Fulano de Tal", 40, 220)));
        assertEquals("Valor: R$ 10,00\nPara\nFulano de Tal", t);
    }

    @Test
    public void montaUrlComParametros() throws Exception {
        String u = ShareTexto.url("https://luccacfra.github.io/meu-painel/?x=1#h", null, "Valor\nR$ 25,00 & 100%", false);
        assertTrue(u.startsWith("https://luccacfra.github.io/meu-painel/?title=Comprovante&text="));
        String txt = u.substring(u.indexOf("&text=") + 6);
        assertEquals("Valor\nR$ 25,00 & 100%", URLDecoder.decode(txt, "UTF-8"));
        assertTrue(!txt.contains("+") && !txt.contains("&"));
        assertTrue(ShareTexto.url(null, "Pix", "", true).endsWith("?title=Pix&text=&erro=ocr"));
    }
}
