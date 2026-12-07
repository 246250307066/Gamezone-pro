package com.example.gamezonepro;

import android.os.Bundle;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.util.Log;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "MainActivity";
    private static final int PDF_PAGE_WIDTH = 595;
    private static final int PDF_PAGE_HEIGHT = 842;
    private static final int PDF_MARGIN = 48;

    private WebView webView;
    private ActivityResultLauncher<String> pdfFileLauncher;
    private byte[] pendingPdfBytes;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView != null && webView.canGoBack()) {
                    webView.goBack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        pdfFileLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/pdf"),
                uri -> {
                    if (uri == null) {
                        pendingPdfBytes = null;
                        return;
                    }
                    writePendingPdf(uri);
                });

        webView = new WebView(this);
        ViewCompat.setOnApplyWindowInsetsListener(webView, (view, windowInsets) -> {
            Insets safeInsets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom);
            return windowInsets;
        });
        setContentView(webView);

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);

        webView.addJavascriptInterface(new ReportShareBridge(), "AndroidBridge");
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok,
                                (dialog, which) -> result.confirm())
                        .setNegativeButton(android.R.string.cancel,
                                (dialog, which) -> result.cancel())
                        .setOnCancelListener(dialog -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue,
                                      JsPromptResult result) {
                EditText input = new EditText(MainActivity.this);
                input.setText(defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setView(input)
                        .setPositiveButton(android.R.string.ok,
                                (dialog, which) -> result.confirm(input.getText().toString()))
                        .setNegativeButton(android.R.string.cancel,
                                (dialog, which) -> result.cancel())
                        .setOnCancelListener(dialog -> result.cancel())
                        .show();
                return true;
            }
        });
        webView.setWebViewClient(new WebViewClient());

        webView.loadUrl("file:///android_asset/index.html");
    }

    private class ReportShareBridge {
        @JavascriptInterface
        public void saveAsPdf(String title, String content, String fileName) {
            String safeTitle = title == null || title.trim().isEmpty() ? "GameZone Report" : title;
            String safeFileName = createPdfFileName(fileName, safeTitle);
            try {
                byte[] pdfBytes = createPdf(safeTitle, content == null ? "" : content);
                runOnUiThread(() -> {
                    pendingPdfBytes = pdfBytes;
                    try {
                        pdfFileLauncher.launch(safeFileName);
                    } catch (ActivityNotFoundException exception) {
                        pendingPdfBytes = null;
                        Log.e(TAG, "No document provider is available to save the PDF.", exception);
                        Toast.makeText(MainActivity.this, "Unable to open a location to save the PDF.", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException exception) {
                Log.e(TAG, "Unable to create the requested PDF.", exception);
                runOnUiThread(() ->
                        Toast.makeText(MainActivity.this, "Unable to create the PDF.", Toast.LENGTH_LONG).show());
            }
        }

    }

    private byte[] createPdf(String title, String content) throws IOException {
        Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bodyPaint.setTextSize(10f);
        bodyPaint.setTypeface(Typeface.MONOSPACE);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setTextSize(18f);
        titlePaint.setTypeface(Typeface.DEFAULT_BOLD);

        Paint footerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        footerPaint.setTextSize(9f);
        footerPaint.setColor(0xFF64748B);

        Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dividerPaint.setColor(0xFFCBD5E1);
        dividerPaint.setStrokeWidth(1f);

        List<String> lines = wrapText(content, bodyPaint, PDF_PAGE_WIDTH - 2 * PDF_MARGIN);
        PdfDocument document = new PdfDocument();
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            int lineIndex = 0;
            int pageNumber = 1;
            do {
                PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(
                        PDF_PAGE_WIDTH, PDF_PAGE_HEIGHT, pageNumber).create();
                PdfDocument.Page page = document.startPage(pageInfo);
                Canvas canvas = page.getCanvas();

                int titleLength = titlePaint.breakText(
                        title, true, PDF_PAGE_WIDTH - 2 * PDF_MARGIN, null);
                canvas.drawText(title.substring(0, titleLength), PDF_MARGIN, 38, titlePaint);
                canvas.drawLine(PDF_MARGIN, 54, PDF_PAGE_WIDTH - PDF_MARGIN, 54, dividerPaint);

                float y = 78;
                while (lineIndex < lines.size() && y <= PDF_PAGE_HEIGHT - PDF_MARGIN - 20) {
                    canvas.drawText(lines.get(lineIndex), PDF_MARGIN, y, bodyPaint);
                    lineIndex++;
                    y += 15;
                }

                canvas.drawText("GameZone  |  Page " + pageNumber,
                        PDF_MARGIN, PDF_PAGE_HEIGHT - 20, footerPaint);
                document.finishPage(page);
                pageNumber++;
            } while (lineIndex < lines.size());

            document.writeTo(output);
            return output.toByteArray();
        } finally {
            document.close();
        }
    }

    private List<String> wrapText(String text, Paint paint, float maxWidth) {
        List<String> lines = new ArrayList<>();
        String[] paragraphs = text.split("\\r?\\n", -1);
        for (String paragraph : paragraphs) {
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }

            int start = 0;
            while (start < paragraph.length()) {
                int characterCount = paint.breakText(
                        paragraph, start, paragraph.length(), true, maxWidth, null);
                int end = Math.min(paragraph.length(), start + Math.max(1, characterCount));
                if (end < paragraph.length()) {
                    int lastSpace = paragraph.lastIndexOf(' ', end);
                    if (lastSpace > start) end = lastSpace;
                }

                lines.add(paragraph.substring(start, end).trim());
                start = end;
                while (start < paragraph.length() && paragraph.charAt(start) == ' ') start++;
            }
        }
        return lines;
    }

    private String createPdfFileName(String fileName, String title) {
        String candidate = fileName == null || fileName.trim().isEmpty() ? title : fileName;
        candidate = candidate.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_+|_+$", "");
        if (candidate.isEmpty()) candidate = "GameZone_Report";
        if (!candidate.toLowerCase(Locale.ROOT).endsWith(".pdf")) candidate += ".pdf";
        return candidate;
    }

    private void writePendingPdf(Uri uri) {
        byte[] pdfBytes = pendingPdfBytes;
        pendingPdfBytes = null;
        if (pdfBytes == null) return;

        try (OutputStream output = getContentResolver().openOutputStream(uri)) {
            if (output == null) throw new IOException("Unable to open the selected PDF destination.");
            output.write(pdfBytes);
        } catch (IOException exception) {
            Log.e(TAG, "Unable to save the PDF to the selected destination.", exception);
            Toast.makeText(this, "Unable to save the PDF.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "PDF saved successfully.", Toast.LENGTH_LONG).show();
    }
}