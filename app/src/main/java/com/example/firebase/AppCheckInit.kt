package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val HARNESS_PREFS_NAME = "ultron_appcheck_harness_prefs"
private const val HARNESS_TOKEN_CONFIGURED_KEY = "harness_debug_token_configured"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

object AppCheckDiagnostics {
    @Volatile
    var providerMode: String = "UNINITIALIZED"

    @Volatile
    var lastTokenError: String? = null
}

private val appCheckInstalled = AtomicBoolean(false)

fun configureAppCheck(context: Context, intent: Intent?) {
    val appContext = context.applicationContext ?: context
    try {
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }

        val siteKey = resolveRecaptchaSiteKey(appContext)

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            val harnessPrefs = appContext.getSharedPreferences(
                HARNESS_PREFS_NAME,
                Context.MODE_PRIVATE
            )

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() ensures the debug secret is persisted before provider init
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                harnessPrefs.edit()
                    .putBoolean(HARNESS_TOKEN_CONFIGURED_KEY, true)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                appCheckInstalled.set(true)
                AppCheckDiagnostics.providerMode = "DEBUG_HARNESS"
                prewarmAppCheckToken()
                Log.d(TAG, "DebugAppCheckProviderFactory installed.")
            } else if (!appCheckInstalled.get()) {
                if (harnessPrefs.getBoolean(HARNESS_TOKEN_CONFIGURED_KEY, false)) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    appCheckInstalled.set(true)
                    AppCheckDiagnostics.providerMode = "DEBUG_HARNESS_PERSISTED"
                    prewarmAppCheckToken()
                    Log.d(TAG, "DebugAppCheckProviderFactory installed with persisted harness secret.")
                } else if (!siteKey.isNullOrBlank()) {
                    // Standalone device running a debug APK without a harness debug token:
                    // use provisioned reCAPTCHA Enterprise attestation so Firebase AI Logic succeeds.
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    appCheckInstalled.set(true)
                    AppCheckDiagnostics.providerMode = "RECAPTCHA_STANDALONE_DEBUG"
                    prewarmAppCheckToken()
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed for standalone debug device.")
                } else {
                    Log.w(TAG, "No debug token in Intent extra and no recaptcha_site_key; falling back to DebugAppCheckProviderFactory.")
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    appCheckInstalled.set(true)
                    AppCheckDiagnostics.providerMode = "DEBUG_FALLBACK"
                    prewarmAppCheckToken()
                }
            }
        } else if (!appCheckInstalled.get()) {
            if (!siteKey.isNullOrBlank()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                appCheckInstalled.set(true)
                AppCheckDiagnostics.providerMode = "RECAPTCHA_RELEASE"
                prewarmAppCheckToken()
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                AppCheckDiagnostics.providerMode = "MISSING_SITE_KEY"
                Log.e(TAG, "recaptcha_site_key string resource not found or blank in package.")
            }
        }
    } catch (e: Exception) {
        AppCheckDiagnostics.lastTokenError = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

private fun prewarmAppCheckToken() {
    try {
        FirebaseAppCheck.getInstance()
            .getAppCheckToken(false)
            .addOnSuccessListener {
                AppCheckDiagnostics.lastTokenError = null
                Log.d(TAG, "App Check token pre-warmed successfully (${AppCheckDiagnostics.providerMode}).")
            }
            .addOnFailureListener { e ->
                AppCheckDiagnostics.lastTokenError = e.localizedMessage ?: e.javaClass.simpleName
                Log.w(TAG, "App Check token pre-warm failed (${AppCheckDiagnostics.providerMode})", e)
            }
    } catch (e: Exception) {
        AppCheckDiagnostics.lastTokenError = e.localizedMessage ?: e.javaClass.simpleName
        Log.w(TAG, "App Check pre-warm threw exception", e)
    }
}

private fun resolveRecaptchaSiteKey(context: Context): String? {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    if (resId == 0) return null
    return context.getString(resId).takeIf { it.isNotBlank() }
}
