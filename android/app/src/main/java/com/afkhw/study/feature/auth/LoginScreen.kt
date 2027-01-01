package com.afkhw.study.feature.auth

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.afkhw.study.core.ui.Bg
import com.afkhw.study.data.EposCookies
import com.afkhw.study.data.EposDefaults
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Вход в ЭПОС через ЕСИА во встроенном WebView.
 * Логин, пароль и коды вводит только пользователь прямо в окне ЕСИА; приложение их не видит.
 * Как только на edu-epos.permkrai.ru появляются cookie сессии (auth_token + profile_id),
 * они сохраняются зашифрованными и экран закрывается.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onCookies: (String) -> Unit, onClose: () -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var status by remember { mutableStateOf("Войдите через ЕСИА — логин, пароль и код подтверждения вводятся только на этом экране") }
    val finished = remember { AtomicBoolean(false) }
    var lastPortalClick by remember { mutableLongStateOf(0L) }

    fun checkCookies(): Boolean {
        val raw = CookieManager.getInstance().getCookie(EDU_URL) ?: return false
        if (!EposCookies.hasSession(raw)) return false
        if (finished.compareAndSet(false, true)) {
            CookieManager.getInstance().flush()
            onCookies(raw)
            onClose()
        }
        return true
    }

    BackHandler { onClose() }

    LaunchedEffect(Unit) {
        while (isActive) {
            if (checkCookies()) break
            val url = webView?.url
            if (url != null) {
                val uri = runCatching { Uri.parse(url) }.getOrNull()
                val isPortal = uri?.host == "auth-epos.permkrai.ru" && uri.path.orEmpty().startsWith("/systems")
                val now = System.currentTimeMillis()
                if (isPortal && now - lastPortalClick > 3000) {
                    lastPortalClick = now
                    status = "Вход выполнен, открываю электронный журнал…"
                    webView?.evaluateJavascript(CLICK_JOURNAL_JS, null)
                }
            }
            delay(1200)
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад") }
            Column(Modifier.weight(1f)) {
                Text("Вход в ЭПОС", style = MaterialTheme.typography.titleLarge)
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = {
                if (!checkCookies()) status = "Пока не вижу входа. Завершите вход через ЕСИА и нажмите «Я вошёл» ещё раз."
            }) { Text("Я вошёл") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            webView = view
                        }
                    }
                    loadUrl(EposDefaults.LOGIN_START_URL)
                }
            },
        )
    }
}

private const val EDU_URL = "https://edu-epos.permkrai.ru"

private const val CLICK_JOURNAL_JS = """
(function () {
  try {
    var links = document.querySelectorAll('a');
    for (var i = 0; i < links.length; i++) {
      var t = (links[i].innerText || links[i].textContent || '');
      if (t.indexOf('Электронный журнал') >= 0 || t.indexOf('Дневник') >= 0) {
        links[i].target = '_self';
        links[i].click();
        return 'clicked';
      }
    }
    return 'notfound';
  } catch (e) { return 'error'; }
})()
"""
