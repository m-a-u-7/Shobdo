package com.codepotro.borno.kiebord.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.codepotro.borno.kiebord.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun ensureFirebaseApp(context: Context): FirebaseApp? {
    val appContext = context.applicationContext ?: context
    return if (FirebaseApp.getApps(appContext).isEmpty()) {
        FirebaseApp.initializeApp(appContext)
    } else {
        FirebaseApp.getInstance()
    }
}

private fun validateGoogleSignInConfig(context: Context): Result<String> {
    val app = ensureFirebaseApp(context)
    val projectId = app?.options?.projectId.orEmpty()
    if (projectId == "kiebord-ci-placeholder" || projectId == "remixed-project-id" || projectId.isBlank()) {
        return Result.failure(
            IllegalStateException(
                "This APK was built with placeholder Firebase config. Add google-services.json and rebuild."
            )
        )
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id).trim()
    } catch (_: Exception) {
        ""
    }
    if (clientId.isBlank()) {
        return Result.failure(
            IllegalStateException("Google Sign-In configuration missing (default_web_client_id).")
        )
    }
    return Result.success(clientId)
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
): Job? {
    ensureFirebaseApp(context)
    if (FirebaseAuth.getInstance().currentUser != null) {
        onAuthSuccess()
        return null
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return null
    }
    val clientId = validateGoogleSignInConfig(context).getOrElse {
        onUnauthenticated()
        return null
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    return scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                withTimeout(AUTH_TIMEOUT_MS) {
                    FirebaseAuth.getInstance()
                        .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .await()
                }
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: (String?) -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    val clientId = validateGoogleSignInConfig(context).getOrElse { err ->
        onAuthError(err.localizedMessage ?: "Google Sign-In is not configured.")
        return
    }

    scope.launch {
        try {
            val cred = requestGoogleCredential(activity, credentialManager, clientId)
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                withTimeout(AUTH_TIMEOUT_MS) {
                    FirebaseAuth.getInstance()
                        .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .await()
                }
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned by Google Sign-In.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            val detail = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
            val hint = if (detail.contains("developer", ignoreCase = true) ||
                detail.contains("10", ignoreCase = true) ||
                detail.contains("caller", ignoreCase = true) ||
                detail.contains("reauth", ignoreCase = true)
            ) {
                "Sign-in was blocked ($detail). Check SHA-1 fingerprint & Play Services."
            } else {
                "Sign-in did not finish. If it closed right after selecting your Gmail, ensure Google Play Services works and this APK's SHA-1 matches Firebase."
            }
            onAuthCancelled(hint)
        } catch (e: TimeoutCancellationException) {
            Log.e("Auth", "Firebase signInWithCredential timed out", e)
            onAuthError("Google Sign-In timed out. Check your internet connection or VPN and try again.")
        } catch (e: CancellationException) {
            // Rethrow cooperative cancellation so composition cleanup is not logged as an auth failure.
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(friendlyAuthError(e))
        }
    }
}

private suspend fun requestGoogleCredential(
    activity: Activity,
    credentialManager: CredentialManager,
    clientId: String
): androidx.credentials.Credential {
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(
            GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        )
        .build()
    return try {
        credentialManager.getCredential(activity, primaryRequest).credential
    } catch (e: NoCredentialException) {
        Log.w("Auth", "GetSignInWithGoogleOption found no credential; trying GetGoogleIdOption fallback", e)
        requestFallbackGoogleIdCredential(activity, credentialManager, clientId)
    } catch (e: GetCredentialUnsupportedException) {
        Log.w("Auth", "GetSignInWithGoogleOption unsupported; trying GetGoogleIdOption fallback", e)
        requestFallbackGoogleIdCredential(activity, credentialManager, clientId)
    } catch (e: GetCredentialProviderConfigurationException) {
        Log.w("Auth", "GetSignInWithGoogleOption provider config error; trying GetGoogleIdOption fallback", e)
        requestFallbackGoogleIdCredential(activity, credentialManager, clientId)
    }
}

private suspend fun requestFallbackGoogleIdCredential(
    activity: Activity,
    credentialManager: CredentialManager,
    clientId: String
): androidx.credentials.Credential {
    val fallbackOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(false)
        .build()
    val fallbackRequest = GetCredentialRequest.Builder()
        .addCredentialOption(fallbackOption)
        .build()
    return credentialManager.getCredential(activity, fallbackRequest).credential
}

private fun friendlyAuthError(e: Exception): String {
    if (e is FirebaseNetworkException) {
        return "Network error during Google Sign-In. Check internet/VPN and try again."
    }
    if (e is FirebaseAuthException) {
        return when (e.errorCode) {
            "ERROR_OPERATION_NOT_ALLOWED" ->
                "Google Sign-In is disabled in Firebase Authentication for this project."
            "ERROR_INVALID_CREDENTIAL" ->
                "Google ID token was rejected (client ID or APK SHA-1 mismatch with Firebase)."
            "ERROR_USER_DISABLED" ->
                "This Google account is disabled."
            else -> e.localizedMessage ?: "Authentication failed (${e.errorCode})."
        }
    }
    val msg = e.localizedMessage.orEmpty()
    return when {
        "NoCredential" in e::class.java.simpleName || "no credentials" in msg.lowercase() ->
            "No Google account available in Play Services on this device."
        "10:" in msg || "DEVELOPER_ERROR" in msg ->
            "SHA-1 fingerprint mismatch with Firebase OAuth config (Developer Error 10)."
        msg.isNotBlank() -> msg
        else -> "Google Sign-In failed. Please try again."
    }
}

fun signOutGoogle(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                FirebaseAuth.getInstance().signOut()
                onSignOutComplete()
            }
        }
    }
}

private const val AUTH_TIMEOUT_MS = 20_000L
