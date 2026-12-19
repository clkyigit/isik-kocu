package com.clkyigit.isikkocu

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

enum class AiEffect(val id: String, val label: Int, val height: Boolean = false) {
    SLIM("slim", R.string.lk_slim),
    FULL("full", R.string.lk_full),
    MUSCULAR("muscular", R.string.lk_musc),
    TALL("tall", R.string.lk_tall, true),
    SHORT("short", R.string.lk_short, true)
}

class CloudError(val code: String) : Exception(code)

/**
 * Firebase üzerinden kredili YZ düzenleme. google-services.json eklenmemişse [available] false döner.
 */
object Cloud {
    private const val REGION = "europe-west1"

    var available by mutableStateOf(false)
        private set
    var user by mutableStateOf<String?>(null) // e-posta
        private set
    var credits by mutableStateOf<Int?>(null)
        private set
    /** İlk girişte hoş geldin kredisi verildiyse true (bir kez gösterilir) */
    var welcome by mutableStateOf(false)

    private var appCtx: Context? = null

    /** Test APK: App Check hata ayıklama jetonu (Firebase > App Check > Hata ayıklama jetonları'na eklenir) */
    var debugToken by mutableStateOf<String?>(null)
        private set
    /** Test sürümünde son sunucu hatası (tanı için). */
    var lastError by mutableStateOf<String?>(null)

    private fun prepareDebugToken(context: Context): String {
        val app = FirebaseApp.getInstance()
        val prefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store." + app.persistenceKey, Context.MODE_PRIVATE
        )
        val key = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
        return prefs.getString(key, null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString(key, it).commit()
        }
    }

    fun init(context: Context) {
        appCtx = context.applicationContext
        available = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
        if (!available) return
        if (BuildConfig.DEBUG) runCatching { debugToken = prepareDebugToken(context) }
        runCatching {
            val factory: AppCheckProviderFactory = if (BuildConfig.DEBUG) {
                // Test sürümü: debug sağlayıcı (token'ı Firebase konsolunda kaydet)
                Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
                    .getMethod("getInstance").invoke(null) as AppCheckProviderFactory
            } else PlayIntegrityAppCheckProviderFactory.getInstance()
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
        }.onFailure { Log.w("NaysPicCloud", "App Check", it) }
        val u = FirebaseAuth.getInstance().currentUser
        user = u?.email
        linkedState = u != null && !u.isAnonymous
    }

    val signedIn get() = available && FirebaseAuth.getInstance().currentUser != null

    /** Google hesabı bağlı mı (misafir değil) */
    var linkedState by mutableStateOf(false)
        private set
    val linked get() = signedIn && linkedState

    /** YZ ekranı açılınca: hesap yoksa görünmez (misafir) hesap oluşturur. */
    suspend fun ensureSession() {
        if (!available) return
        if (FirebaseAuth.getInstance().currentUser == null) {
            FirebaseAuth.getInstance().signInAnonymously().await()
            linkedState = false
            user = null
        }
        refreshBalance()
    }

    private fun functions() = FirebaseFunctions.getInstance(REGION)

    private suspend fun call(name: String, data: Map<String, Any?>, timeoutSec: Long = 30): Map<*, *> {
        try {
            val r = functions().getHttpsCallable(name).withTimeout(timeoutSec, TimeUnit.SECONDS).call(data).await()
            return r.getData() as? Map<*, *> ?: emptyMap<String, Any>()
        } catch (e: FirebaseFunctionsException) {
            lastError = "$name: ${e.code.name} ${e.message ?: ""} ${e.details ?: ""}".trim()
            throw CloudError(e.message ?: e.code.name)
        } catch (e: CloudError) {
            throw e
        } catch (e: Exception) {
            lastError = "$name: ${e.javaClass.simpleName} ${e.message ?: ""}".trim()
            throw e
        }
    }

    private suspend fun googleCredential(activity: Activity): com.google.firebase.auth.AuthCredential {
        val ctx = activity.applicationContext
        val id = ctx.resources.getIdentifier("default_web_client_id", "string", ctx.packageName)
        if (id == 0) throw CloudError("no-client-id")
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(ctx.getString(id))
            .build()
        Leave.expected = true
        val result = CredentialManager.create(activity).getCredential(
            activity, GetCredentialRequest.Builder().addCredentialOption(option).build()
        )
        val cred = result.credential
        if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw CloudError("bad-credential")
        }
        return GoogleAuthProvider.getCredential(GoogleIdTokenCredential.createFrom(cred.data).idToken, null)
    }

    /**
     * Misafir hesabı Google hesabına bağlar (krediler aynı hesapta kalır).
     * Bu Google hesabı daha önce kullanılmışsa o hesaba geçer ve misafirdeki krediler taşınır.
     */
    suspend fun linkGoogle(activity: Activity) {
        val auth = FirebaseAuth.getInstance()
        val credential = googleCredential(activity)
        val current = auth.currentUser
        if (current == null) {
            auth.signInWithCredential(credential).await()
        } else if (current.isAnonymous) {
            try {
                current.linkWithCredential(credential).await()
            } catch (e: com.google.firebase.auth.FirebaseAuthUserCollisionException) {
                val oldToken = current.getIdToken(false).await().token
                auth.signInWithCredential(credential).await()
                if (oldToken != null) runCatching { call("merge", mapOf("fromToken" to oldToken)) }
            }
        }
        val u = auth.currentUser
        user = u?.email
        linkedState = u != null && !u.isAnonymous
        refreshBalance()
        Credits.processPending()
    }

    /**
     * Uygulama hesabı (e-posta + şifre). create = true: yeni hesap (misafir hesap bu hesaba dönüşür,
     * krediler aynen kalır). create = false: var olan hesaba giriş (misafirdeki krediler taşınır).
     */
    suspend fun emailAccount(email: String, password: String, create: Boolean) {
        val auth = FirebaseAuth.getInstance()
        val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(email.trim(), password)
        val current = auth.currentUser
        try {
            if (create) {
                if (current != null && current.isAnonymous) current.linkWithCredential(credential).await()
                else auth.createUserWithEmailAndPassword(email.trim(), password).await()
                runCatching { auth.currentUser?.sendEmailVerification()?.await() }
            } else {
                val oldToken = if (current != null && current.isAnonymous) current.getIdToken(false).await().token else null
                auth.signInWithEmailAndPassword(email.trim(), password).await()
                if (oldToken != null) runCatching { call("merge", mapOf("fromToken" to oldToken)) }
            }
        } catch (e: com.google.firebase.auth.FirebaseAuthUserCollisionException) {
            throw CloudError("email-in-use")
        } catch (e: com.google.firebase.auth.FirebaseAuthWeakPasswordException) {
            throw CloudError("weak-password")
        } catch (e: com.google.firebase.auth.FirebaseAuthInvalidCredentialsException) {
            throw CloudError(if (create) "bad-email" else "wrong-password")
        } catch (e: com.google.firebase.auth.FirebaseAuthInvalidUserException) {
            throw CloudError("no-user")
        }
        val u = auth.currentUser
        user = u?.email
        linkedState = u != null && !u.isAnonymous
        refreshBalance()
        Credits.processPending()
    }

    suspend fun resetPassword(email: String) {
        FirebaseAuth.getInstance().sendPasswordResetEmail(email.trim()).await()
    }

    fun signOut() {
        if (!available) return
        FirebaseAuth.getInstance().signOut()
        user = null
        credits = null
        linkedState = false
    }

    suspend fun deleteAccount() {
        call("deleteAccount", emptyMap())
        signOut()
    }

    suspend fun refreshBalance() {
        if (!signedIn) return
        runCatching { call("balance", emptyMap()) }
            .onSuccess { r ->
                lastError = null
                (r["credits"] as? Number)?.toInt()?.let { credits = it }
                if (r["welcome"] == true) welcome = true
            }
    }

    /** Satın almayı sunucuda doğrulatır; başarılıysa true (tüketilebilir). */
    suspend fun redeem(productId: String, token: String): Boolean {
        val r = call("redeem", mapOf("productId" to productId, "token" to token))
        (r["credits"] as? Number)?.toInt()?.let { credits = it }
        return true
    }

    suspend fun report(reason: String, effect: String) {
        call("report", mapOf("reason" to reason, "effect" to effect))
    }

    /** Kırpılmış kişi bölgesini düzenletir. 1 kredi. */
    /** Son başarılı düzenlemenin kimliği (iade için). */
    var lastEditId: String? = null
        private set

    /** YZ sonucu kullanılamadığında krediyi geri ister; iade edildiyse true. */
    suspend fun refund(): Boolean {
        val id = lastEditId ?: return false
        lastEditId = null
        return runCatching {
            val r = call("refund", mapOf("editId" to id))
            (r["credits"] as? Number)?.toInt()?.let { credits = it }
            r["refunded"] == true
        }.getOrDefault(false)
    }

    suspend fun edit(region: Bitmap, effect: AiEffect, strong: Boolean): Bitmap {
        val b64 = withContext(Dispatchers.Default) {
            val out = ByteArrayOutputStream()
            region.compress(Bitmap.CompressFormat.JPEG, 92, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
        val r = call(
            "aiEdit",
            mapOf("image" to b64, "effect" to effect.id, "strength" to if (strong) "medium" else "light"),
            timeoutSec = 120
        )
        lastEditId = r["editId"] as? String
        (r["credits"] as? Number)?.toInt()?.let { credits = it }
        val data = r["image"] as? String ?: throw CloudError("no-image")
        return withContext(Dispatchers.Default) {
            val bytes = Base64.decode(data, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?.copy(Bitmap.Config.ARGB_8888, false) ?: throw CloudError("bad-image")
        }
    }
}
