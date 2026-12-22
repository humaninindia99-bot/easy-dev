package com.easydev.app.ui

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.easydev.app.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * "Continue with Google" via Credential Manager.
 *
 * Needs a Web OAuth client ID (BuildConfig.GOOGLE_WEB_CLIENT_ID, from the
 * GOOGLE_WEB_CLIENT_ID gradle property / env). When it is empty the UI shows
 * a graceful "not configured" message instead of crashing. The returned ID
 * token is exchanged at POST /auth/google on the companion/Zen backend.
 */
object GoogleSignIn {
    val configured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    sealed interface Result {
        data class Success(val idToken: String) : Result
        data class Failure(val message: String, val cancelled: Boolean = false, val noAccount: Boolean = false) : Result
    }

    suspend fun requestIdToken(context: Context): Result {
        if (!configured) return Result.Failure("GOOGLE_WEB_CLIENT_ID is empty")
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        return try {
            val response = CredentialManager.create(context).getCredential(context, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val google = GoogleIdTokenCredential.createFrom(credential.data)
                Result.Success(google.idToken)
            } else {
                Result.Failure("Unexpected credential type: ${credential.type}")
            }
        } catch (e: GetCredentialCancellationException) {
            Result.Failure(e.message ?: "cancelled", cancelled = true)
        } catch (e: NoCredentialException) {
            // No on-device Google account: caller falls back to browser OAuth.
            Result.Failure("No Google account available on this device", noAccount = true)
        } catch (e: Exception) {
            Result.Failure(e.message ?: "Google sign-in failed")
        }
    }
}
