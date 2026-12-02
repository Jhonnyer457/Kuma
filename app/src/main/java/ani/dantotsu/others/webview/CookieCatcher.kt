package ani.dantotsu.others.webview

import android.annotation.SuppressLint
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import ani.dantotsu.R
import ani.dantotsu.themes.ThemeManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.getSerializableExtraCompat
import eu.kanade.tachiyomi.util.system.setDefaultSettings
import eu.kanade.tachiyomi.util.system.setUserAgent
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class CookieCatcher : AppCompatActivity() {
    private var webView: WebView? = null
    private var cookies: CookieManager? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager(this).applyTheme()
        setupWebView()
        loadFromIntent()
    }

    /** launchMode=singleTask: sin esto, abrir otra extension reutilizaba la pagina de la anterior. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        cookies?.flush()
        loadFromIntent()
    }

    private fun setupWebView() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val process = Application.getProcessName()
            if (packageName != process) WebView.setDataDirectorySuffix(process)
        }
        setContentView(R.layout.activity_discord)
        val wv = findViewById<WebView>(R.id.discordWebview)
        webView = wv
        cookies = Injekt.get<NetworkHelper>().cookieJar.manager
        cookies?.setAcceptCookie(true)
        cookies?.setAcceptThirdPartyCookies(wv, true)
        wv.setDefaultSettings()
        WebView.setWebContentsDebuggingEnabled(true)
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                super.onPageFinished(view, finishedUrl)
                cookies?.flush()
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                cookies?.flush()
            }
        }
    }

    private fun loadFromIntent() {
        val wv = webView ?: return
        val url = intent.getStringExtra("url") ?: getString(R.string.cursed_yt)
        val headers = intent
            .getSerializableExtraCompat<HashMap<String, String>>("headers")
            ?: hashMapOf()
        // OkHttp devuelve las cabeceras en minusculas ("user-agent"): buscar sin distinguir mayusculas.
        // cf_clearance va ligada al User-Agent, asi que debe ser el mismo que usa la extension.
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?.takeIf { it.isNotBlank() }
            ?: NetworkHelper.defaultUserAgentProvider()
        wv.setUserAgent(ua)
        val extra = headers.filterKeys {
            !it.equals("User-Agent", true) && !it.equals("Accept-Encoding", true) &&
                !it.equals("Host", true) && !it.equals("Cookie", true)
        }
        wv.loadUrl(url, extra)
    }

    override fun onPause() {
        super.onPause()
        Injekt.get<NetworkHelper>().cookieJar.flush()
    }

    override fun onDestroy() {
        Injekt.get<NetworkHelper>().cookieJar.flush()
        super.onDestroy()
    }
}
