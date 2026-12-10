package io.github.almeldawy.prieres;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Application « Prières » : affiche le site GitHub Pages dans une WebView.
 * - Le contenu se met à jour tout seul : chaque modification publiée sur GitHub apparaît dans l'application.
 * - Hors ligne : le service worker du site garde les fichiers sur le téléphone après la première ouverture.
 * - L'application vérifie aussi s'il existe une nouvelle version de l'APK sur GitHub et propose de l'installer.
 */
public class MainActivity extends Activity {

    // Le site est rangé dans l'application : aucune connexion n'est nécessaire
    private static final String SITE_URL = LocalSite.START_URL;
    private static final String OFFLINE_PAGE = "file:///android_asset/hors_ligne.html";
    private static final String RELEASES_API =
            "https://api.github.com/repos/almeldawy/horaires_de_priere_sans_api/releases/latest";

    private static final int REQ_LOCATION = 1;
    private static final int REQ_FILE = 2;
    private static final int REQ_NOTIF = 3;

    private WebView webView;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        // Fond de démarrage assorti au mode du téléphone (clair ou sombre)
        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        webView.setBackgroundColor(Color.parseColor(night ? "#0B1A2E" : "#F7F3EA"));
        setContentView(webView);
        setupFullScreen();

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setAllowFileAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);

        webView.addJavascriptInterface(new AppBridge(), "AndroidApp");
        webView.setWebViewClient(new SiteClient());
        webView.setWebChromeClient(new SiteChromeClient());

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(SITE_URL);
        }

        checkForApkUpdate();
        AdhanScheduler.scheduleNext(this);
        NotifScheduler.scheduleNext(this);
    }

    // ------------------------------------------------------------------
    // Plein écran : barre d'état (heure, wifi…) et barre de navigation masquées.
    // Un glissement depuis le haut ou le bas de l'écran les fait réapparaître un instant.
    // ------------------------------------------------------------------
    private void setupFullScreen() {
        if (Build.VERSION.SDK_INT >= 28) {
            // Les barres masquées, la page peut occuper toute la hauteur, y compris à côté de l'encoche
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        // Seule l'encoche de l'appareil photo est évitée, pour ne pas cacher le haut de la page
        webView.setOnApplyWindowInsetsListener((View v, WindowInsets insets) -> {
            int top = 0, bottom = 0, left = 0, right = 0;
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                top = insets.getDisplayCutout().getSafeInsetTop();
                bottom = insets.getDisplayCutout().getSafeInsetBottom();
                left = insets.getDisplayCutout().getSafeInsetLeft();
                right = insets.getDisplayCutout().getSafeInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });
        hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    // Après une fenêtre (mise à jour, choix de fichier, impression…), on masque à nouveau les barres
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        webView.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    // ------------------------------------------------------------------
    // Navigation : le site reste dans l'application, les autres liens s'ouvrent dans le navigateur
    // ------------------------------------------------------------------
    private class SiteClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            String scheme = u.getScheme();
            if ("file".equals(scheme)) return false;
            if (LocalSite.isLocal(u)) return false;
            openExternal(u);
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            WebResourceResponse r = LocalSite.intercept(getApplicationContext(), request);
            return r != null ? r : super.shouldInterceptRequest(view, request);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            // Première ouverture sans internet : rien n'est encore gardé sur le téléphone
            if (request.isForMainFrame()) view.loadUrl(OFFLINE_PAGE);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            // Le bouton « Imprimer le mois » du site utilise l'impression d'Android
            view.evaluateJavascript(
                    "if(window.AndroidApp){window.print=function(){AndroidApp.print(document.title);};}",
                    null);
        }
    }

    private class SiteChromeClient extends WebChromeClient {
        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
            if (hasLocationPermission()) {
                callback.invoke(origin, true, false);
                return;
            }
            geoOrigin = origin;
            geoCallback = callback;
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/*");
            try {
                startActivityForResult(Intent.createChooser(intent, "Choisir un adhân"), REQ_FILE);
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                return false;
            }
            return true;
        }
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION && geoCallback != null) {
            geoCallback.invoke(geoOrigin, hasLocationPermission(), false);
            geoCallback = null;
            geoOrigin = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE && fileCallback != null) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
            fileCallback.onReceiveValue(result);
            fileCallback = null;
        }
    }

    // ------------------------------------------------------------------
    // Pont JavaScript : impression et bouton « Réessayer » de la page hors ligne
    // ------------------------------------------------------------------
    private class AppBridge {
        @JavascriptInterface
        public void print(final String title) {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                if (pm == null) return;
                String name = (title == null || title.isEmpty()) ? "Horaires des prières" : title;
                pm.print(name, webView.createPrintDocumentAdapter(name),
                        new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
            });
        }

        /** Programme reçu de la page : horaires des 30 prochains jours (calculés par le site). */
        @JavascriptInterface
        public void setAdhanSchedule(String json) {
            AdhanScheduler.savePlan(getApplicationContext(), json);
            boolean enabled = false;
            try { enabled = new JSONObject(json).optBoolean("enabled", false); } catch (Exception ignored) { }
            if (enabled) runOnUiThread(MainActivity.this::askNotificationPermission);
        }

        @JavascriptInterface
        public void testAdhan(int volume) {
            Intent play = new Intent(MainActivity.this, AdhanService.class)
                    .setAction(AdhanService.ACTION_PLAY)
                    .putExtra("test", true)
                    .putExtra("volume", volume);
            runOnUiThread(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(play);
                    else startService(play);
                } catch (Exception ignored) { }
            });
        }

        /** Notifications d'entrée des prières et rappels (horaires calculés par la page). */
        @JavascriptInterface
        public void setNotifSchedule(String json) {
            NotifScheduler.savePlan(getApplicationContext(), json);
            boolean enabled = false;
            try { enabled = new JSONObject(json).optBoolean("enabled", false); } catch (Exception ignored) { }
            if (enabled) runOnUiThread(MainActivity.this::askNotificationPermission);
        }

        /** Son choisi dans Réglages (« main » ou « fajr »), gardé dans l'application. */
        @JavascriptInterface
        public boolean setAdhanSound(String which, String base64, String name) {
            return AdhanSounds.save(getApplicationContext(), which, base64);
        }

        @JavascriptInterface
        public void clearAdhanSound(String which) {
            AdhanSounds.clear(getApplicationContext(), which);
        }

        @JavascriptInterface
        public void stopAdhan() {
            runOnUiThread(() -> startService(new Intent(MainActivity.this, AdhanService.class)
                    .setAction(AdhanService.ACTION_STOP)));
        }

        @JavascriptInterface
        public void reload() {
            runOnUiThread(() -> webView.loadUrl(SITE_URL));
        }
    }

    // Android 13 et plus : autorisation d'afficher la notification de l'adhân (demandée une fois)
    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences p = getSharedPreferences("maj", MODE_PRIVATE);
        if (p.getBoolean("notifDemandee", false)) return;
        p.edit().putBoolean("notifDemandee", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
    }

    private void openExternal(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Mise à jour de l'APK : compare avec la dernière version publiée sur GitHub
    // ------------------------------------------------------------------
    private void checkForApkUpdate() {
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONObject rel = new JSONObject(sb.toString());
                String tag = rel.optString("tag_name", "");        // ex. « v12 »
                int latest = Integer.parseInt(tag.replaceAll("[^0-9]", ""));
                if (latest <= BuildConfig.VERSION_CODE) return;

                String apkUrl = rel.optString("html_url", "");
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        if (a.optString("name", "").endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url", apkUrl);
                            break;
                        }
                    }
                }
                SharedPreferences prefs = getSharedPreferences("maj", MODE_PRIVATE);
                if (prefs.getInt("ignoree", 0) == latest) return;

                final String url = apkUrl;
                final int version = latest;
                new Handler(Looper.getMainLooper()).post(() -> showUpdateDialog(url, version));
            } catch (Exception ignored) {
                // Pas d'internet ou pas encore de version publiée : on réessaiera à la prochaine ouverture
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    private void showUpdateDialog(String url, int version) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("Mise à jour disponible")
                .setMessage("Une nouvelle version de l'application (1.0." + version + ") est disponible. "
                        + "Voulez-vous la télécharger et l'installer ?")
                .setPositiveButton("Mettre à jour", (d, w) -> openExternal(Uri.parse(url)))
                .setNegativeButton("Plus tard", null)
                .setNeutralButton("Ignorer cette version", (d, w) ->
                        getSharedPreferences("maj", MODE_PRIVATE).edit().putInt("ignoree", version).apply())
                .show();
    }
}
