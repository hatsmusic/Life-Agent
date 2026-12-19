package me.botswork.app;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Scan-to-sign-in on the website (Life 2.0.24).
 *
 * QR payload contract: <service>/qr-login?t=<ticket>
 * Anything else is refused in plain words and never opened.
 * Flow: camera preview (Camera2) -> ZXing core decode ->
 * POST /api/auth/qr/scan {ticket} (Bearer) -> native confirm
 * page showing the browser/device info the server returns ->
 * POST /api/auth/qr/confirm {ticket, approve}. Scanning alone
 * never signs anything in; the explicit confirm tap does.
 *
 * Camera permission reuses the existing PermissionSheet chain
 * (explanation first, then the system dialog, denied guidance).
 */
public class QrScanActivity extends Activity {
    public static final String EXTRA_TICKET = "qr_ticket";
    private static final int CAMERA_REQUEST = 2001;

    private static final int STATE_SCANNING = 1;
    private static final int STATE_CHECKING = 2;
    private static final int STATE_CONFIRM = 3;
    private static final int STATE_RESULT = 4;
    private static final int STATE_ERROR = 5;

    private Ui ui;
    private FrameLayout root;
    private TextureView preview;
    private View overlay;          // confirm/loading/result/error
    private TextView hintView;
    private TextView torchButton;
    private int state = STATE_SCANNING;
    private String ticket = "";
    private JSONObject scanInfo;
    private boolean busy = false;
    private long decodePausedUntil = 0;

    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader imageReader;
    private Size previewSize;
    private int sensorOrientation = 90;
    private boolean hasFlash = false;
    private boolean torchOn = false;
    private volatile boolean decoding = false;
    private volatile boolean cameraOpening = false;
    private Dialog permissionSheet;

    /** Strict payload check; returns the ticket or null. */
    public static String ticketFromUrl(String text) {
        try {
            if (text == null) return null;
            String trimmed = text.trim();
            if (trimmed.length() > 1024) return null;
            Uri uri = Uri.parse(trimmed);
            if (!"https".equals(uri.getScheme())) return null;
            String host = uri.getHost();
            if (!AppConfig.SERVICE_HOST.equals(host)
                    && !("auth." + AppConfig.SERVICE_HOST).equals(host)) return null;
            String path = uri.getPath();
            if (!"/qr-login".equals(path) && !"/qr-login/".equals(path)) {
                return null;
            }
            String t = uri.getQueryParameter("t");
            if (t == null || t.length() < 8 || t.length() > 512) return null;
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '-' || c == '_'
                        || c == '.' || c == '~';
                if (!ok) return null;
            }
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        if (!SessionStore.isLoggedIn(this)) {
            Toast.makeText(this,
                    AuthStrings.t(this, AuthStrings.LOGIN_FIRST),
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        buildUi();
        String extra = getIntent() == null ? null
                : getIntent().getStringExtra(EXTRA_TICKET);
        if (BiometricGate.shouldPrompt(this)) {
            // Confirming a web sign-in is sensitive: the gate
            // covers it too. Fallback leaves the session intact.
            int avail = BiometricGate.availability(this);
            if (avail != BiometricGate.AVAILABLE) {
                Toast.makeText(this,
                        BiometricGate.unavailableText(this, avail),
                        Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            showMessage(AuthStrings.t(this, AuthStrings.BIO_TITLE),
                    AuthStrings.t(this, AuthStrings.BIO_SUB), false);
            BiometricGate.prompt(this,
                    AuthStrings.t(this, AuthStrings.BIO_SUB),
                    new BiometricGate.Callback() {
                @Override public void onSuccess() { startFlow(extra); }
                @Override public void onFallback(String message) {
                    finish();
                }
            });
            return;
        }
        startFlow(extra);
    }

    private void startFlow(String extraTicket) {
        if (extraTicket != null && extraTicket.length() > 0) {
            ticket = extraTicket;
            checkTicket();
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCameraWhenReady();
        } else {
            permissionSheet = PermissionSheet.showExplanation(
                    this, ui, PermissionSheet.normalizeLang(null),
                    PermissionSheet.KIND_CAMERA, null, true,
                    new PermissionSheet.Callback() {
                @Override public void onContinue() {
                    permissionSheet = null;
                    requestPermissions(
                            new String[]{Manifest.permission.CAMERA},
                            CAMERA_REQUEST);
                }
                @Override public void onDecline() {
                    permissionSheet = null;
                    finish();
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode != CAMERA_REQUEST) return;
        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCameraWhenReady();
        } else {
            showError(AuthStrings.t(this, AuthStrings.QR_NETWORK),
                    true);
            boolean canRetry =
                    shouldShowRequestPermissionRationale(
                            Manifest.permission.CAMERA);
            permissionSheet = PermissionSheet.showDenied(this, ui,
                    PermissionSheet.normalizeLang(null),
                    PermissionSheet.KIND_CAMERA, canRetry,
                    new Runnable() {
                @Override public void run() {
                    permissionSheet = null;
                    requestPermissions(
                            new String[]{Manifest.permission.CAMERA},
                            CAMERA_REQUEST);
                }
            });
        }
    }

    // ---------------- UI ----------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        ScanFrameView frame = new ScanFrameView(this);
        root.addView(frame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 8), Ui.dp(this, 8),
                Ui.dp(this, 8), Ui.dp(this, 8));
        Ui.IconView close = new Ui.IconView(this, Ui.ICON_CLOSE, 0xFFFFFFFF)
                .glyph(22);
        close.setContentDescription(
                AuthStrings.t(this, AuthStrings.QR_CLOSE));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(close, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView title = new TextView(this);
        title.setText(AuthStrings.t(this, AuthStrings.QR_TITLE));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(18);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(Ui.dp(this, 4), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        torchButton = new TextView(this);
        torchButton.setText(AuthStrings.t(this, AuthStrings.QR_TORCH));
        torchButton.setTextColor(0xFFFFFFFF);
        torchButton.setTextSize(15);
        torchButton.setGravity(Gravity.CENTER);
        torchButton.setMinHeight(Ui.dp(this, 48));
        torchButton.setPadding(Ui.dp(this, 14), Ui.dp(this, 10),
                Ui.dp(this, 14), Ui.dp(this, 10));
        torchButton.setVisibility(View.GONE);
        torchButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                torchOn = !torchOn;
                torchButton.setAlpha(torchOn ? 1f : 0.65f);
                applyTorch();
            }
        });
        top.addView(torchButton);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(top, topLp);

        hintView = new TextView(this);
        hintView.setText(AuthStrings.t(this, AuthStrings.QR_HINT));
        hintView.setTextColor(0xFFFFFFFF);
        hintView.setTextSize(15);
        hintView.setGravity(Gravity.CENTER);
        hintView.setPadding(Ui.dp(this, 24), Ui.dp(this, 16),
                Ui.dp(this, 24), Ui.dp(this, 28));
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        hintLp.gravity = Gravity.BOTTOM;
        root.addView(hintView, hintLp);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            final View topBar = top;
            final View hint = hintView;
            root.setOnApplyWindowInsetsListener(
                    new View.OnApplyWindowInsetsListener() {
                @Override public WindowInsets onApplyWindowInsets(
                        View v, WindowInsets insets) {
                    android.graphics.Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
                    topBar.setPadding(Ui.dp(QrScanActivity.this, 8),
                            bars.top + Ui.dp(QrScanActivity.this, 8),
                            Ui.dp(QrScanActivity.this, 8),
                            Ui.dp(QrScanActivity.this, 8));
                    hint.setPadding(Ui.dp(QrScanActivity.this, 24),
                            Ui.dp(QrScanActivity.this, 16),
                            Ui.dp(QrScanActivity.this, 24),
                            bars.bottom + Ui.dp(QrScanActivity.this, 20));
                    return insets;
                }
            });
            root.requestApplyInsets();
        }
        setContentView(root);
    }

    /** Centered scan frame with corner brackets (self-drawn). */
    private static final class ScanFrameView extends View {
        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        ScanFrameView(Context ctx) {
            super(ctx);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setColor(0xFFFFFFFF);
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float size = Math.min(w * 0.72f, h * 0.5f);
            float left = (w - size) / 2f;
            float top = (h - size) / 2f - h * 0.04f;
            float len = size * 0.16f;
            paint.setStrokeWidth(Ui.dp(getContext(), 3));
            // dim outside the frame
            android.graphics.Paint dim = new android.graphics.Paint();
            dim.setColor(0x66000000);
            c.drawRect(0, 0, w, top, dim);
            c.drawRect(0, top + size, w, h, dim);
            c.drawRect(0, top, left, top + size, dim);
            c.drawRect(left + size, top, w, top + size, dim);
            float r = Ui.dp(getContext(), 18);
            android.graphics.Path p = new android.graphics.Path();
            // top-left
            p.moveTo(left, top + len);
            p.lineTo(left, top + r);
            p.quadTo(left, top, left + r, top);
            p.lineTo(left + len, top);
            // top-right
            p.moveTo(left + size - len, top);
            p.lineTo(left + size - r, top);
            p.quadTo(left + size, top, left + size, top + r);
            p.lineTo(left + size, top + len);
            // bottom-right
            p.moveTo(left + size, top + size - len);
            p.lineTo(left + size, top + size - r);
            p.quadTo(left + size, top + size, left + size - r, top + size);
            p.lineTo(left + size - len, top + size);
            // bottom-left
            p.moveTo(left + len, top + size);
            p.lineTo(left + r, top + size);
            p.quadTo(left, top + size, left, top + size - r);
            p.lineTo(left, top + size - len);
            c.drawPath(p, paint);
        }
    }

    private void setOverlay(View v) {
        if (overlay != null) root.removeView(overlay);
        overlay = v;
        if (v != null) {
            root.addView(v, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }
    }

    private LinearLayout overlayCard() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.bg);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 24), Ui.dp(this, 56),
                Ui.dp(this, 24), Ui.dp(this, 32));
        scroll.addView(card);
        setOverlay(scroll);
        return card;
    }

    private TextView cardTitle(LinearLayout card, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(ui.fg);
        t.setTextSize(24);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.25f);
        card.addView(t);
        return t;
    }

    private TextView cardBody(LinearLayout card, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(ui.sub);
        t.setTextSize(15);
        t.setLineSpacing(0, 1.45f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        t.setLayoutParams(lp);
        card.addView(t);
        return t;
    }

    private TextView cardButton(LinearLayout card, String label,
            boolean primary, View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(primary ? ui.onAccent : ui.fg);
        b.setTextSize(17);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Ui.dp(this, 52));
        b.setPadding(Ui.dp(this, 20), Ui.dp(this, 14),
                Ui.dp(this, 20), Ui.dp(this, 14));
        b.setBackground(ui.box(primary ? ui.accent : ui.card,
                primary ? 0 : ui.border, 999, this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 14);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        card.addView(b);
        return b;
    }

    private void showMessage(String title, String body, boolean spinner) {
        LinearLayout card = overlayCard();
        cardTitle(card, title);
        if (body != null && body.length() > 0) cardBody(card, body);
        if (spinner) {
            ProgressBar p = new ProgressBar(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 24);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            p.setLayoutParams(lp);
            card.addView(p);
        }
    }

    private void showError(String message, final boolean canRescan) {
        state = STATE_ERROR;
        LinearLayout card = overlayCard();
        cardTitle(card, AuthStrings.t(this, AuthStrings.QR_TITLE));
        cardBody(card, message);
        if (canRescan) {
            cardButton(card, AuthStrings.t(this, AuthStrings.QR_RESCAN),
                    true, new View.OnClickListener() {
                @Override public void onClick(View v) { rescan(); }
            });
        }
        cardButton(card, AuthStrings.t(this, AuthStrings.QR_CLOSE),
                false, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
    }

    private void rescan() {
        ticket = "";
        scanInfo = null;
        state = STATE_SCANNING;
        setOverlay(null);
        if (checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCameraWhenReady();
        } else {
            finish();
        }
    }

    // ---------------- QR flow ----------------

    private void onDecoded(String text) {
        String t = ticketFromUrl(text);
        if (t == null) {
            decodePausedUntil = System.currentTimeMillis() + 2500;
            Toast.makeText(this,
                    AuthStrings.t(this, AuthStrings.QR_NOT_BOTWORK),
                    Toast.LENGTH_LONG).show();
            return;
        }
        ticket = t;
        checkTicket();
    }

    private void checkTicket() {
        state = STATE_CHECKING;
        stopCamera();
        showMessage(AuthStrings.t(this, AuthStrings.QR_TITLE),
                AuthStrings.t(this, AuthStrings.QR_CHECKING), true);
        final String t = ticket;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("ticket", t);
                    final Api.Result r = Api.request(QrScanActivity.this,
                            "POST", "/api/auth/qr/scan", body);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing()) return;
                            if (r.ok() && r.json != null) {
                                scanInfo = r.json;
                                showConfirm();
                            } else if (r.status == 401) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_SESSION_DEAD),
                                        false);
                            } else if (r.status == 404
                                    || r.status == 410
                                    || r.status == 409
                                    || r.status == 400) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_EXPIRED), true);
                            } else {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_NETWORK), true);
                            }
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!isFinishing()) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_NETWORK), true);
                            }
                        }
                    });
                }
            }
        }, "qr-scan").start();
    }

    /** Rows of browser/device info, whatever shape the server sent. */
    private List<String[]> infoRows() {
        List<String[]> rows = new ArrayList<String[]>();
        String email = SessionStore.email(this);
        String name = SessionStore.displayName(this);
        rows.add(new String[]{
                AuthStrings.t(this, AuthStrings.QR_ACCOUNT),
                name.length() > 0 ? name + " · " + email : email});
        if (scanInfo == null) return rows;
        String[] keys = {"browser", "device", "deviceName", "os",
                "platform", "userAgent", "user_agent", "ua", "ip",
                "location", "region", "city", "country", "ipRegion",
                "ipCountry", "name", "summary", "label",
                "createdAt", "expiresAt"};
        List<JSONObject> scopes = new ArrayList<JSONObject>();
        scopes.add(scanInfo);
        String[] nested = {"device", "browser", "info", "client",
                "request", "data"};
        for (String n : nested) {
            JSONObject o = scanInfo.optJSONObject(n);
            if (o != null) scopes.add(o);
        }
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (JSONObject scope : scopes) {
            for (String k : keys) {
                Object v = scope.opt(k);
                if (v == null || v instanceof JSONObject) continue;
                String value = String.valueOf(v).trim();
                if (value.length() == 0 || "null".equals(value)) continue;
                if (!seen.add(k + "=" + value)) continue;
                rows.add(new String[]{
                        AuthStrings.t(this, AuthStrings.QR_DEVICE)
                                + " · " + k, value});
            }
        }
        if (rows.size() == 1) {
            // Unknown shape: surface any plain string fields
            // except ticket/token-like ones, never secrets.
            Iterator<String> it = scanInfo.keys();
            while (it.hasNext() && rows.size() < 6) {
                String k = it.next();
                String lk = k.toLowerCase(java.util.Locale.US);
                if (lk.contains("ticket") || lk.contains("token")
                        || lk.contains("secret") || lk.contains("code")) {
                    continue;
                }
                Object v = scanInfo.opt(k);
                if (v instanceof String
                        && ((String) v).trim().length() > 0) {
                    rows.add(new String[]{
                            AuthStrings.t(this, AuthStrings.QR_DEVICE)
                                    + " · " + k, (String) v});
                }
            }
        }
        return rows;
    }

    private void showConfirm() {
        state = STATE_CONFIRM;
        LinearLayout card = overlayCard();
        cardTitle(card, AuthStrings.t(this, AuthStrings.QR_CONFIRM_TITLE));
        cardBody(card, AuthStrings.t(this, AuthStrings.QR_CONFIRM_BODY));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(ui.box(ui.card, ui.border, 20, this));
        info.setPadding(Ui.dp(this, 18), Ui.dp(this, 8),
                Ui.dp(this, 18), Ui.dp(this, 8));
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = Ui.dp(this, 20);
        info.setLayoutParams(infoLp);
        for (String[] row : infoRows()) {
            TextView label = new TextView(this);
            label.setText(row[0]);
            label.setTextColor(ui.sub);
            label.setTextSize(13);
            label.setPadding(0, Ui.dp(this, 10), 0, 0);
            info.addView(label);
            TextView value = new TextView(this);
            value.setText(row[1]);
            value.setTextColor(ui.fg);
            value.setTextSize(16);
            value.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
            info.addView(value);
        }
        card.addView(info);
        final TextView confirm = cardButton(card,
                AuthStrings.t(this, AuthStrings.QR_CONFIRM), true,
                new View.OnClickListener() {
            @Override public void onClick(View v) { doConfirm(true); }
        });
        cardButton(card, AuthStrings.t(this, AuthStrings.QR_CANCEL),
                false, new View.OnClickListener() {
            @Override public void onClick(View v) { doConfirm(false); }
        });
        confirm.requestFocus();
    }

    private void doConfirm(final boolean approve) {
        if (busy) return;
        busy = true;
        showMessage(AuthStrings.t(this, AuthStrings.QR_CONFIRM_TITLE),
                AuthStrings.t(this, AuthStrings.QR_CONFIRMING), true);
        final String t = ticket;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("ticket", t);
                    body.put("approve", approve);
                    final Api.Result r = Api.request(QrScanActivity.this,
                            "POST", "/api/auth/qr/confirm", body);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            busy = false;
                            if (isFinishing()) return;
                            if (r.ok()) {
                                showResult(approve);
                            } else if (r.status == 401) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_SESSION_DEAD),
                                        false);
                            } else if (r.status == 404
                                    || r.status == 410
                                    || r.status == 409
                                    || r.status == 400) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_EXPIRED), true);
                            } else {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_NETWORK), true);
                            }
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            busy = false;
                            if (!isFinishing()) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_NETWORK), true);
                            }
                        }
                    });
                }
            }
        }, "qr-confirm").start();
    }

    private void showResult(boolean approve) {
        state = STATE_RESULT;
        LinearLayout card = overlayCard();
        cardTitle(card, AuthStrings.t(this, AuthStrings.QR_TITLE));
        cardBody(card, AuthStrings.t(this, approve
                ? AuthStrings.QR_SUCCESS : AuthStrings.QR_CANCELLED));
        cardButton(card, AuthStrings.t(this, AuthStrings.DONE), true,
                new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
    }

    @Override
    public void onBackPressed() {
        if (busy) return;
        if (state == STATE_CONFIRM) {
            doConfirm(false);
            return;
        }
        super.onBackPressed();
    }

    // ---------------- Camera2 + ZXing ----------------

    private void startCameraWhenReady() {
        state = STATE_SCANNING;
        setOverlay(null);
        if (preview.isAvailable()) {
            openCamera();
        } else {
            preview.setSurfaceTextureListener(
                    new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(
                        SurfaceTexture st, int w, int h) {
                    openCamera();
                }
                @Override public void onSurfaceTextureSizeChanged(
                        SurfaceTexture st, int w, int h) {
                    configureTransform(w, h);
                }
                @Override public boolean onSurfaceTextureDestroyed(
                        SurfaceTexture st) {
                    return true;
                }
                @Override public void onSurfaceTextureUpdated(
                        SurfaceTexture st) {}
            });
        }
    }

    private void openCamera() {
        if (camera != null || cameraOpening) return;
        cameraOpening = true;
        try {
            CameraManager cm = (CameraManager)
                    getSystemService(Context.CAMERA_SERVICE);
            String cameraId = null;
            CameraCharacteristics chars = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer facing = c.get(
                        CameraCharacteristics.LENS_FACING);
                if (facing != null && facing
                        == CameraCharacteristics.LENS_FACING_BACK) {
                    cameraId = id;
                    chars = c;
                    break;
                }
                if (cameraId == null) {
                    cameraId = id;
                    chars = c;
                }
            }
            if (cameraId == null || chars == null) {
                cameraOpening = false;
                showError(AuthStrings.t(this, AuthStrings.QR_NETWORK),
                        false);
                return;
            }
            Integer so = chars.get(
                    CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            Boolean flash = chars.get(
                    CameraCharacteristics.FLASH_INFO_AVAILABLE);
            hasFlash = flash != null && flash;
            torchButton.setVisibility(hasFlash ? View.VISIBLE : View.GONE);
            StreamConfigurationMap map = chars.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            previewSize = chooseSize(
                    map.getOutputSizes(SurfaceTexture.class), 1920, 1080);
            Size decodeSize = chooseSize(
                    map.getOutputSizes(ImageFormat.YUV_420_888), 1280, 960);
            imageReader = ImageReader.newInstance(decodeSize.getWidth(),
                    decodeSize.getHeight(), ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(
                    new ImageReader.OnImageAvailableListener() {
                @Override public void onImageAvailable(ImageReader reader) {
                    decodeFrame(reader);
                }
            }, cameraHandler());
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice device) {
                    cameraOpening = false;
                    camera = device;
                    createSession();
                }
                @Override public void onDisconnected(CameraDevice device) {
                    cameraOpening = false;
                    device.close();
                    if (camera == device) camera = null;
                }
                @Override public void onError(CameraDevice device,
                        int error) {
                    device.close();
                    if (camera == device) camera = null;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!isFinishing()
                                    && state == STATE_SCANNING) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_NETWORK), true);
                            }
                        }
                    });
                }
            }, cameraHandler());
        } catch (Exception e) {
            cameraOpening = false;
            showError(AuthStrings.t(this, AuthStrings.QR_NETWORK), true);
        }
    }

    private Handler cameraHandler() {
        if (cameraThread == null) {
            cameraThread = new HandlerThread("qr-camera");
            cameraThread.start();
            cameraHandler = new Handler(cameraThread.getLooper());
        }
        return cameraHandler;
    }

    private Size chooseSize(Size[] sizes, int maxW, int maxH) {
        Size best = null;
        long bestArea = 0;
        if (sizes != null) {
            for (Size s : sizes) {
                if (s.getWidth() > maxW || s.getHeight() > maxH) continue;
                long area = (long) s.getWidth() * s.getHeight();
                if (area > bestArea) {
                    bestArea = area;
                    best = s;
                }
            }
        }
        return best != null ? best : new Size(1280, 720);
    }

    private void createSession() {
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            if (st == null || camera == null) return;
            st.setDefaultBufferSize(previewSize.getWidth(),
                    previewSize.getHeight());
            configureTransform(preview.getWidth(), preview.getHeight());
            final Surface previewSurface = new Surface(st);
            List<Surface> surfaces = Arrays.asList(previewSurface,
                    imageReader.getSurface());
            camera.createCaptureSession(surfaces,
                    new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(
                        CameraCaptureSession s) {
                    session = s;
                    startPreview(previewSurface);
                }
                @Override public void onConfigureFailed(
                        CameraCaptureSession s) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!isFinishing()) {
                                showError(AuthStrings.t(
                                        QrScanActivity.this,
                                        AuthStrings.QR_NETWORK), true);
                            }
                        }
                    });
                }
            }, cameraHandler());
        } catch (Exception e) {
            showError(AuthStrings.t(this, AuthStrings.QR_NETWORK), true);
        }
    }

    private CaptureRequest.Builder previewRequest(Surface surface)
            throws CameraAccessException {
        CaptureRequest.Builder b = camera.createCaptureRequest(
                CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(surface);
        b.addTarget(imageReader.getSurface());
        b.set(CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        b.set(CaptureRequest.CONTROL_AE_MODE,
                CaptureRequest.CONTROL_AE_MODE_ON);
        if (hasFlash) {
            b.set(CaptureRequest.FLASH_MODE, torchOn
                    ? CaptureRequest.FLASH_MODE_TORCH
                    : CaptureRequest.FLASH_MODE_OFF);
        }
        return b;
    }

    private Surface lastPreviewSurface;

    private void startPreview(Surface surface) {
        lastPreviewSurface = surface;
        try {
            session.setRepeatingRequest(
                    previewRequest(surface).build(), null,
                    cameraHandler());
        } catch (Exception ignored) {}
    }

    private void applyTorch() {
        if (session == null || camera == null
                || lastPreviewSurface == null) return;
        try {
            session.setRepeatingRequest(
                    previewRequest(lastPreviewSurface).build(), null,
                    cameraHandler());
        } catch (Exception ignored) {}
    }

    private void configureTransform(int viewW, int viewH) {
        if (previewSize == null || viewW == 0 || viewH == 0) return;
        int rotation = getWindowManager().getDefaultDisplay()
                .getRotation();
        Matrix matrix = new Matrix();
        RectF viewRect = new RectF(0, 0, viewW, viewH);
        float cx = viewRect.centerX();
        float cy = viewRect.centerY();
        if (rotation == Surface.ROTATION_90
                || rotation == Surface.ROTATION_270) {
            RectF bufferRect = new RectF(0, 0, previewSize.getHeight(),
                    previewSize.getWidth());
            bufferRect.offset(cx - bufferRect.centerX(),
                    cy - bufferRect.centerY());
            matrix.setRectToRect(viewRect, bufferRect,
                    Matrix.ScaleToFit.FILL);
            float scale = Math.max((float) viewH / previewSize.getHeight(),
                    (float) viewW / previewSize.getWidth());
            matrix.postScale(scale, scale, cx, cy);
            matrix.postRotate(90 * (rotation - 2), cx, cy);
        } else {
            // Center-crop fill for portrait/landscape upright.
            float scale = Math.max(
                    (float) viewW / previewSize.getHeight(),
                    (float) viewH / previewSize.getWidth());
            float scaledW = previewSize.getHeight() * scale;
            float scaledH = previewSize.getWidth() * scale;
            matrix.setScale(scaledW / viewW, scaledH / viewH, cx, cy);
        }
        preview.setTransform(matrix);
    }

    private void decodeFrame(ImageReader reader) {
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
            if (state != STATE_SCANNING || decoding
                    || System.currentTimeMillis() < decodePausedUntil) {
                return;
            }
            decoding = true;
            int w = image.getWidth();
            int h = image.getHeight();
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int rowStride = plane.getRowStride();
            int pixelStride = plane.getPixelStride();
            byte[] yuv = new byte[w * h];
            if (pixelStride == 1 && rowStride == w) {
                buffer.get(yuv, 0, Math.min(yuv.length, buffer.remaining()));
            } else {
                byte[] row = new byte[rowStride];
                for (int y = 0; y < h; y++) {
                    int pos = y * rowStride;
                    if (pos >= buffer.limit()) break;
                    buffer.position(pos);
                    int len = Math.min(rowStride, buffer.remaining());
                    buffer.get(row, 0, len);
                    for (int x = 0; x < w; x++) {
                        int idx = x * pixelStride;
                        yuv[y * w + x] = idx < len ? row[idx] : 0;
                    }
                }
            }
            String text = decodeYuv(yuv, w, h);
            if (text == null && (sensorOrientation == 90
                    || sensorOrientation == 270)) {
                // Phone held upright: sensor frame is sideways.
                byte[] rotated = rotate90(yuv, w, h,
                        sensorOrientation == 90);
                text = decodeYuv(rotated, h, w);
            }
            if (text != null) {
                final String decoded = text;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing() && state == STATE_SCANNING) {
                            onDecoded(decoded);
                        }
                    }
                });
            }
        } catch (Exception ignored) {
        } finally {
            decoding = false;
            if (image != null) image.close();
        }
    }

    private String decodeYuv(byte[] yuv, int w, int h) {
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(
                    yuv, w, h, 0, 0, w, h, false);
            BinaryBitmap bitmap = new BinaryBitmap(
                    new HybridBinarizer(source));
            Map<DecodeHintType, Object> hints =
                    new EnumMap<DecodeHintType, Object>(
                            DecodeHintType.class);
            List<BarcodeFormat> formats = new ArrayList<BarcodeFormat>();
            formats.add(BarcodeFormat.QR_CODE);
            hints.put(DecodeHintType.POSSIBLE_FORMATS, formats);
            MultiFormatReader reader = new MultiFormatReader();
            reader.setHints(hints);
            Result result = reader.decodeWithState(bitmap);
            return result == null ? null : result.getText();
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] rotate90(byte[] src, int w, int h, boolean clockwise) {
        byte[] out = new byte[src.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int v = src[y * w + x] & 0xFF;
                if (clockwise) {
                    out[x * h + (h - 1 - y)] = (byte) v;
                } else {
                    out[(w - 1 - x) * h + y] = (byte) v;
                }
            }
        }
        return out;
    }

    private void stopCamera() {
        cameraOpening = false;
        try {
            if (session != null) {
                session.close();
                session = null;
            }
        } catch (Exception ignored) {}
        try {
            if (camera != null) {
                camera.close();
                camera = null;
            }
        } catch (Exception ignored) {}
        try {
            if (imageReader != null) {
                imageReader.close();
                imageReader = null;
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopCamera();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (state == STATE_SCANNING && camera == null
                && checkSelfPermission(Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED
                && ticket.length() == 0) {
            startCameraWhenReady();
        }
    }

    @Override
    protected void onDestroy() {
        if (permissionSheet != null) {
            try { permissionSheet.dismiss(); } catch (Exception ignored) {}
            permissionSheet = null;
        }
        stopCamera();
        if (cameraThread != null) {
            cameraThread.quitSafely();
            cameraThread = null;
        }
        super.onDestroy();
    }
}
