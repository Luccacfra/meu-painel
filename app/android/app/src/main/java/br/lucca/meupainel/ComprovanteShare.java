package br.lucca.meupainel;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

// comprovante compartilhado (texto, imagem ou PDF) → texto. OCR no aparelho, nada é enviado.
final class ComprovanteShare {

    interface Pronto {
        void texto(String titulo, String texto, boolean erroOcr);
    }

    private static final String TAG = "ComprovanteShare";

    private ComprovanteShare() {}

    static boolean ehShare(Intent i) {
        if (i == null) return false;
        String a = i.getAction();
        return Intent.ACTION_SEND.equals(a) || Intent.ACTION_SEND_MULTIPLE.equals(a);
    }

    // true se vai fazer OCR (demora); o resultado chega em pronto, na thread principal
    static boolean ler(Context ctx, Intent i, Pronto pronto) {
        String assunto = i.getStringExtra(Intent.EXTRA_SUBJECT);
        CharSequence cs = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String legenda = cs == null ? "" : cs.toString().trim();
        Uri uri = primeiroUri(i);
        String tipo = i.getType();
        if (uri != null && (tipo == null || tipo.endsWith("/*") || "*/*".equals(tipo))) {
            String t = ctx.getContentResolver().getType(uri);
            if (t != null) tipo = t;
        }
        boolean pdf = tipo != null && tipo.startsWith("application/pdf");
        boolean img = tipo != null && tipo.startsWith("image/");
        if (uri == null || (!pdf && !img)) {
            pronto.texto(assunto, legenda, false);
            return false;
        }
        Context app = ctx.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String txt = "";
            try {
                txt = pdf ? ocrPdf(app, uri) : ocr(InputImage.fromFilePath(app, uri));
            } catch (Throwable e) {
                Log.w(TAG, "OCR falhou", e);
            }
            String fim = txt.trim();
            boolean vazio = fim.isEmpty();
            if (!legenda.isEmpty() && !fim.contains(legenda)) fim = fim.isEmpty() ? legenda : fim + "\n" + legenda;
            String f = fim;
            main.post(() -> pronto.texto(assunto, f, vazio));
        }, "ocr-comprovante").start();
        return true;
    }

    private static Uri primeiroUri(Intent i) {
        try {
            if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
                ArrayList<Uri> us = Build.VERSION.SDK_INT >= 33
                    ? i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class)
                    : i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (us != null && !us.isEmpty()) return us.get(0);
            } else {
                Uri u = Build.VERSION.SDK_INT >= 33
                    ? i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class)
                    : i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) return u;
            }
        } catch (Exception ignored) {}
        if (i.getClipData() != null && i.getClipData().getItemCount() > 0) return i.getClipData().getItemAt(0).getUri();
        return null;
    }

    // roda em thread de fundo: espera o ML Kit terminar
    private static String ocr(InputImage img) throws Exception {
        TextRecognizer r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        try {
            Task<Text> t = r.process(img);
            Text res = Tasks.await(t);
            List<ShareTexto.Linha> ls = new ArrayList<>();
            for (Text.TextBlock b : res.getTextBlocks()) {
                for (Text.Line l : b.getLines()) {
                    Rect bx = l.getBoundingBox();
                    if (bx == null) ls.add(new ShareTexto.Linha(l.getText(), 0, ls.size() * 1000, ls.size() * 1000 + 1));
                    else ls.add(new ShareTexto.Linha(l.getText(), bx.left, bx.top, bx.bottom));
                }
            }
            return ShareTexto.juntar(ls);
        } finally {
            r.close();
        }
    }

    // PdfRenderer precisa de arquivo com seek: copia para o cache, desenha as 2 primeiras páginas a ~2x e faz OCR
    private static String ocrPdf(Context ctx, Uri uri) throws Exception {
        File f = new File(ctx.getCacheDir(), "comprovante.pdf");
        try (InputStream in = ctx.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(f)) {
            if (in == null) return "";
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer pr = new PdfRenderer(pfd)) {
            int pags = Math.min(2, pr.getPageCount());
            for (int p = 0; p < pags; p++) {
                Bitmap bmp;
                try (PdfRenderer.Page pg = pr.openPage(p)) {
                    float esc = Math.min(2f, 2600f / Math.max(pg.getWidth(), pg.getHeight()));
                    int w = Math.max(1, Math.round(pg.getWidth() * esc)), h = Math.max(1, Math.round(pg.getHeight() * esc));
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE); // PDF sem fundo vira preto no OCR
                    pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                }
                String t = ocr(InputImage.fromBitmap(bmp, 0));
                bmp.recycle();
                if (!t.trim().isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(t.trim());
                }
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        return sb.toString();
    }
}
