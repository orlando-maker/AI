package com.orlandonell.tailtrack.ui

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.orlandonell.tailtrack.BuildConfig

/**
 * Optional Google Sign-In through Credential Manager. The local pilot profile is always the default;
 * signing in only attaches an identifier. The button is hidden unless a web client ID was configured at build time.
 */
object GoogleAuth {
    val isConfigured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    data class Result(val id: String, val name: String?)

    suspend fun signIn(activity: Activity): Result {
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val response = CredentialManager.create(activity).getCredential(activity, request)
        val cred = response.credential
        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val g = GoogleIdTokenCredential.createFrom(cred.data)
            return Result(g.id, g.displayName)
        }
        error("Unexpected sign-in response")
    }
}
