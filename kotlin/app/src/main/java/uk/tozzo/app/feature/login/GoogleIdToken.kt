package uk.tozzo.app.feature.login

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import uk.tozzo.app.BuildConfig

/** What came out of Google's account picker. */
sealed interface GoogleIdToken {
    data class Token(
        val value: String,
    ) : GoogleIdToken

    /** The person closed the picker. */
    data object Cancelled : GoogleIdToken

    /** No Google services, or this build's certificate is not registered in the Google Cloud project. */
    data object Unavailable : GoogleIdToken
}

/** Opens Google's account picker over [activity]. */
@Suppress("SwallowedException")
suspend fun requestGoogleIdToken(activity: Context): GoogleIdToken {
    val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    return try {
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            GoogleIdToken.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken)
        } else {
            GoogleIdToken.Unavailable
        }
    } catch (e: GetCredentialCancellationException) {
        cancellationOf(e.message)
    } catch (_: GetCredentialException) {
        GoogleIdToken.Unavailable
    } catch (_: GoogleIdTokenParsingException) {
        GoogleIdToken.Unavailable
    }
}

/**
 * Google reports "[16] Account reauth failed." as a cancellation too: it closes the picker after the account is
 * chosen when it does not accept this app, so that one must not pass in silence.
 */
internal fun cancellationOf(message: String?): GoogleIdToken =
    if (message?.contains("reauth", ignoreCase = true) == true) GoogleIdToken.Unavailable else GoogleIdToken.Cancelled
