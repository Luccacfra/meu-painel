package br.lucca.meupainel;

import android.content.Intent;
import android.os.Bundle;
import android.webkit.WebView;
import android.widget.Toast;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(WidgetBridge.class);
        super.onCreate(savedInstanceState);
        guardarAba(getIntent());
        // recriada (rotação etc.): o compartilhamento já foi tratado
        if (savedInstanceState == null) compartilhado(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        guardarAba(intent);
        super.onNewIntent(intent);
        setIntent(intent);
        compartilhado(intent);
    }

    @Override
    public void onPause() {
        super.onPause();
        // ao sair do app, o widget mostra o que acabou de ser salvo
        PainelWidget.atualizarTodos(this);
    }

    // aba pedida pelo widget, lida pelo app ao abrir
    private void guardarAba(Intent intent) {
        if (intent != null && intent.hasExtra(PainelWidget.EXTRA_ABA)) {
            WidgetBridge.abaPendente = intent.getStringExtra(PainelWidget.EXTRA_ABA);
        }
    }

    // comprovante compartilhado: vira texto e abre o painel com ?title=&text= (o mesmo do share_target do PWA)
    private void compartilhado(Intent intent) {
        if (!ComprovanteShare.ehShare(intent)) return;
        boolean ocr = ComprovanteShare.ler(this, intent, (titulo, texto, erro) -> {
            if (isFinishing() || isDestroyed() || getBridge() == null) return;
            WebView wv = getBridge().getWebView();
            if (wv != null) wv.loadUrl(ShareTexto.url(getBridge().getAppUrl(), titulo, texto, erro));
        });
        if (ocr) Toast.makeText(this, "Lendo comprovante…", Toast.LENGTH_SHORT).show();
        intent.setAction(Intent.ACTION_MAIN); // não repetir se a Activity voltar com o mesmo Intent
    }
}
