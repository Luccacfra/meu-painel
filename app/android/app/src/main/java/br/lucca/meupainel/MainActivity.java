package br.lucca.meupainel;

import android.content.Intent;
import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(WidgetBridge.class);
        super.onCreate(savedInstanceState);
        guardarAba(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        guardarAba(intent);
        super.onNewIntent(intent);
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
}
