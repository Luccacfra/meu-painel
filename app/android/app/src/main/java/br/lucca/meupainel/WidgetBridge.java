package br.lucca.meupainel;

import android.content.Intent;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

// ponte mínima entre o painel (JS) e o widget
@CapacitorPlugin(name = "WidgetBridge")
public class WidgetBridge extends Plugin {

    static volatile String abaPendente;

    @PluginMethod
    public void atualizar(PluginCall call) {
        PainelWidget.atualizarTodos(getContext());
        call.resolve();
    }

    @PluginMethod
    public void abaPendente(PluginCall call) {
        JSObject r = new JSObject();
        String a = abaPendente;
        abaPendente = null;
        if (a != null) r.put("aba", a);
        call.resolve(r);
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        if (intent == null || !intent.hasExtra(PainelWidget.EXTRA_ABA)) return;
        abaPendente = null;
        JSObject d = new JSObject();
        d.put("aba", intent.getStringExtra(PainelWidget.EXTRA_ABA));
        notifyListeners("abrirAba", d, true);
    }
}
