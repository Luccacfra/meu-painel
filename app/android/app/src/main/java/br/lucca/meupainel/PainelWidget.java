package br.lucca.meupainel;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;

// widget da tela inicial: lê o resumo que o painel grava em Preferences (chave "widget")
public class PainelWidget extends AppWidgetProvider {

    static final String EXTRA_ABA = "aba";
    private static final int[] ITENS = { R.id.w_t1, R.id.w_t2, R.id.w_t3 };

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) mgr.updateAppWidget(id, montar(ctx));
    }

    static void atualizarTodos(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, PainelWidget.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews v = montar(ctx);
        for (int id : ids) mgr.updateAppWidget(id, v);
    }

    private static RemoteViews montar(Context ctx) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_painel);
        JSONObject d = null;
        try {
            String s = ctx.getSharedPreferences("CapacitorStorage", Context.MODE_PRIVATE).getString("widget", null);
            if (s != null) d = new JSONObject(s);
        } catch (Exception ignored) {}

        if (d == null) {
            v.setTextViewText(R.id.w_saldo, "Abra o app");
            v.setTextViewText(R.id.w_conta, "Os dados aparecem aqui depois da primeira abertura.");
            v.setViewVisibility(R.id.w_hora, View.GONE);
            v.setTextViewText(R.id.w_hoje, "");
            for (int id : ITENS) v.setViewVisibility(id, View.GONE);
        } else {
            v.setTextViewText(R.id.w_saldo, d.optString("saldo", "—"));
            String at = d.optString("at", "");
            v.setTextViewText(R.id.w_hora, at.isEmpty() ? "" : "às " + at);
            v.setViewVisibility(R.id.w_hora, at.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.w_conta, d.optString("conta", "Nenhuma conta à vista"));
            v.setTextViewText(R.id.w_hoje, d.optString("hoje", "Nada pra hoje"));
            JSONArray l = d.optJSONArray("itens");
            for (int i = 0; i < ITENS.length; i++) {
                String t = l != null && i < l.length() ? l.optString(i, "") : "";
                v.setTextViewText(ITENS[i], "•  " + t);
                v.setViewVisibility(ITENS[i], t.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }
        v.setOnClickPendingIntent(R.id.w_raiz, abrir(ctx, null, 0));
        v.setOnClickPendingIntent(R.id.w_fin, abrir(ctx, "fin", 1));
        v.setOnClickPendingIntent(R.id.w_trab, abrir(ctx, "trab", 2));
        return v;
    }

    private static PendingIntent abrir(Context ctx, String aba, int req) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setAction(aba == null ? Intent.ACTION_MAIN : "br.lucca.meupainel.ABRIR_" + aba);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (aba != null) i.putExtra(EXTRA_ABA, aba);
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
