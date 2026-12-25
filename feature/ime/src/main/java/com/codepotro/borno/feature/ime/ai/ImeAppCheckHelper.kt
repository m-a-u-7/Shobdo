package com.codepotro.borno.feature.ime.ai

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ensures Firebase App Check is configured when the InputMethodService starts directly
 * in a fresh process without MainActivity having run yet. MainActivity.onCreate() still
 * runs configureAppCheck(this, intent) first whenever launched and calls [markInitialized].
 */
object ImeAppCheckHelper {
    private const val TAG = "ImeAppCheck"
    private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

    private val initialized = AtomicBoolean(false)

    fun markInitialized() {
        initialized.set(true)
    }

    fun ensureConfiguredFromIme(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        try {
            val appContext = context.applicationContext ?: context
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            val isDebuggable = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (isDebuggable) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "Installed DebugAppCheckProviderFactory from IME service.")
            } else {
                val resId = appContext.resources.getIdentifier(
                    RECAPTCHA_SITE_KEY_RES,
                    "string",
                    appContext.packageName
                )
                if (resId != 0) {
                    val siteKey = appContext.getString(resId)
                    if (siteKey.isNotBlank() && siteKey != "recaptcha-site-key-pending-publish") {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                        )
                        Log.d(TAG, "Installed RecaptchaAppCheckProviderFactory from IME service.")
                    } else {
                        Log.w(TAG, "recaptcha_site_key is blank or pending publish.")
                    }
                } else {
                    Log.w(TAG, "recaptcha_site_key string resource not found.")
                }
            }
        } catch (e: Exception) {
            // Reset so a subsequent call or MainActivity can retry cleanly.
            initialized.set(false)
            Log.e(TAG, "Failed to initialize App Check from IME service", e)
        }
    }
}
