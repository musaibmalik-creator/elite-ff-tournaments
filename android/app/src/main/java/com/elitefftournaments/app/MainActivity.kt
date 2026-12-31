package com.elitefftournaments.app

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Build
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.app.Activity
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import com.google.firebase.messaging.FirebaseMessaging
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

private val Gold = Color(0xFFFFC107)
private val Black = Color.White
private val Panel = Color(0xFFF5F6F8)
private val Muted = Color(0xFF737373)

private fun showUpiDepositSuccessNotification(context: Context, amount: Double, orderId: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channelId = "esportix_alerts_v2"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(channelId) == null) {
        manager.createNotificationChannel(NotificationChannel(channelId, "ESPORTIX notifications", NotificationManager.IMPORTANCE_HIGH))
    }
    val openApp = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    val pending = PendingIntent.getActivity(
        context, orderId.hashCode(), openApp,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        android.app.Notification.Builder(context, channelId)
    else android.app.Notification.Builder(context)
    val notification = builder
        .setSmallIcon(R.drawable.ic_stat_esportix)
        .setContentTitle("Deposit Successful")
        .setContentText("₹" + String.format(java.util.Locale.US, "%.2f", amount) + " added to your ESPORTIX wallet.")
        .setStyle(android.app.Notification.BigTextStyle().bigText("Your payment has been verified. ₹" + String.format(java.util.Locale.US, "%.2f", amount) + " has been added to your ESPORTIX wallet."))
        .setAutoCancel(true)
        .setContentIntent(pending)
        .setCategory(android.app.Notification.CATEGORY_STATUS)
        .setDefaults(android.app.Notification.DEFAULT_ALL)
        .setWhen(System.currentTimeMillis())
        .build()
    manager.notify(orderId.hashCode(), notification)
}

private fun passwordValidationError(password: String): String? {
    if (password.length < 10) return "Password kam az kam 10 characters ka hona chahiye."
    if (password.length > 72) return "Password 72 characters se zyada nahi ho sakta."
    if (!Regex("[a-z]").containsMatchIn(password)) return "Password mein kam az kam 1 lowercase letter hona chahiye."
    if (!Regex("[A-Z]").containsMatchIn(password)) return "Password mein kam az kam 1 uppercase letter hona chahiye."
    if (!Regex("[0-9]").containsMatchIn(password)) return "Password mein kam az kam 1 number hona chahiye."
    if (!Regex("[^A-Za-z0-9]").containsMatchIn(password)) return "Password mein kam az kam 1 special symbol hona chahiye."
    if (password in listOf("Password123!", "Admin123!", "Welcome123!", "Qwerty123!", "123456789A!", "Iloveyou123!")) return "Ye password bohat common hai. Koi unique password choose karo."
    if (Regex("(.)\\1{4,}").containsMatchIn(password)) return "Ek hi character ko baar baar repeat mat karo."
    return null
}

private object SecureSessionStore {
    private const val PREFS = "esportix_native_session"
    private const val KEY_ALIAS = "esportix_session_aes_v1"
    private fun preferences(context: android.content.Context) = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)

    private fun secretKey(): javax.crypto.SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore")
        store.load(null)
        (store.getKey(KEY_ALIAS, null) as? javax.crypto.SecretKey)?.let { return it }
        val generator = javax.crypto.KeyGenerator.getInstance("AES", "AndroidKeyStore")
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, secretKey())
        return android.util.Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val payload = android.util.Base64.decode(value, android.util.Base64.NO_WRAP)
        if (payload.size <= 12) throw java.io.IOException("Invalid encrypted session")
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secretKey(), javax.crypto.spec.GCMParameterSpec(128, payload.copyOfRange(0, 12)))
        return String(cipher.doFinal(payload.copyOfRange(12, payload.size)), Charsets.UTF_8)
    }

    fun get(context: android.content.Context, name: String): String? {
        val prefs = preferences(context)
        val encrypted = prefs.getString("secure_$name", null)
        if (!encrypted.isNullOrBlank()) return try { decrypt(encrypted) } catch (_: Exception) {
            prefs.edit().remove("secure_$name").apply()
            null
        }
        val legacy = prefs.getString(name, null)
        if (!legacy.isNullOrBlank()) {
            // Keep startup safe on devices where Android Keystore migration fails.
            // The legacy session remains readable so the app can still reach its UI.
            try {
                save(context, mapOf(name to legacy))
                prefs.edit().remove(name).apply()
            } catch (_: Exception) { }
        }
        return legacy
    }

    fun save(context: android.content.Context, values: Map<String, String>) {
        val editor = preferences(context).edit()
        values.forEach { (name, value) -> editor.putString("secure_$name", encrypt(value)).remove(name) }
        editor.apply()
    }

    fun clear(context: android.content.Context) { preferences(context).edit().clear().apply() }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashFile = java.io.File(filesDir, "esportix_last_crash.txt")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                crashFile.writeText(
                    "ESPORTIX CRASH REPORT\\n" +
                    "Time: " + java.time.Instant.now().toString() + "\\n" +
                    error.stackTraceToString().takeLast(12000)
                )
            } catch (_: Exception) { }
            previousHandler?.uncaughtException(thread, error)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                getString(R.string.default_notification_channel_id),
                "ESPORTIX notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Tournament updates, room details and wallet alerts" }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
        // Draw edge-to-edge; Compose applies explicit status/navigation bar insets.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        incomingDeepLink.value = intent?.dataString
        incomingNotificationTournamentId.value = intent?.getStringExtra("esportix_notification_tournament_id")
        setContent { EsporTixApp(incomingDeepLink.value, incomingNotificationTournamentId.value) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingDeepLink.value = intent.dataString
        incomingNotificationTournamentId.value = intent.getStringExtra("esportix_notification_tournament_id")
    }

    override fun onResume() {
        super.onResume()
        notificationResumeTick.intValue++
    }

    companion object {
        private val incomingDeepLink = mutableStateOf<String?>(null)
        private val incomingNotificationTournamentId = mutableStateOf<String?>(null)
        val notificationResumeTick = mutableIntStateOf(0)
        val pendingCrashReport = mutableStateOf<String?>(null)
        fun clearCrashReport(context: Context) {
            try { java.io.File(context.filesDir, "esportix_last_crash.txt").delete() } catch (_: Exception) { }
            pendingCrashReport.value = null
        }
    }
}

private data class AppUpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val apkApiUrl: String, val notes: String)

private object AppUpdateChecker {
    suspend fun latest(currentVersionCode: Int): AppUpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/musaibmalik-creator/elite-ff-tournaments/releases/tags/android-native-beta")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        OkHttpClient().newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val release = JSONObject(response.body?.string().orEmpty())
            val body = release.optString("body")
            val code = Regex("versionCode\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE).find(body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return@withContext null
            val name = Regex("versionName\\s*=\\s*([0-9.]+)", RegexOption.IGNORE_CASE).find(body)?.groupValues?.getOrNull(1) ?: return@withContext null
            if (code <= currentVersionCode) return@withContext null
            val assets = release.optJSONArray("assets") ?: return@withContext null
            var apkUrl = ""
            var apkApiUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                if (asset.optString("name") == "ESPORTIX.apk") {
                    apkUrl = asset.optString("browser_download_url")
                    apkApiUrl = asset.optString("url")
                    break
                }
            }
            if (!apkUrl.startsWith("https://") && !apkApiUrl.startsWith("https://")) return@withContext null
            AppUpdateInfo(code, name, apkUrl, apkApiUrl, body.substringBefore("versionCode=").trim())
        }
    }

    suspend fun download(context: android.content.Context, update: AppUpdateInfo): java.io.File = withContext(Dispatchers.IO) {
        val downloadUrls = listOf(update.apkApiUrl, update.apkUrl).filter { it.startsWith("https://") }.distinct()
        var lastError = "Update download failed."
        var downloaded: java.io.File? = null
        for (url in downloadUrls) {
            val request = Request.Builder().url(url)
                .header("Accept", "application/octet-stream")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()
            OkHttpClient().newCall(request).execute().use { response ->
                if (response.code == 404) {
                    lastError = "Update file not found at download source (HTTP 404)."
                    return@use
                }
                if (!response.isSuccessful) throw IOException("Update download failed: HTTP ${response.code}")
                val body = response.body ?: throw IOException("Update file is empty.")
                if (body.contentLength() in 1..500_000) throw IOException("Downloaded update file is incomplete.")
                val folder = java.io.File(context.cacheDir, "updates")
                if (!folder.exists() && !folder.mkdirs()) throw IOException("Cannot prepare update folder.")
                val apk = java.io.File(folder, "ESPORTIX-${update.versionCode}.apk")
                body.byteStream().use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                if (!apk.exists() || apk.length() < 500_000L) {
                    apk.delete()
                    throw IOException("Update download incomplete. Please retry.")
                }
                downloaded = apk
                return@use
            }
            if (downloaded != null) break
        }
        downloaded ?: throw IOException(lastError)
    }

    fun install(context: android.content.Context, apk: java.io.File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(Intent.EXTRA_RETURN_RESULT, true)
        context.startActivity(intent)
    }
}

private object Backend {
    private const val BASE = "https://yenhkcditizmcekjeswy.supabase.co"
    private const val KEY = "sb_publishable_W5nO87IBUz1ic5Z0G1ZVPw_3KY8U1qD"
    private val client = OkHttpClient()
    private val jsonType = "application/json".toMediaType()

    fun request(path: String, token: String? = null, method: String = "GET", body: JSONObject? = null, prefer: String? = null): String {
        val builder = Request.Builder().url(BASE + path).header("apikey", KEY)
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        else builder.header("Authorization", "Bearer $KEY")
        if (prefer != null) builder.header("Prefer", prefer)
        when (method) {
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(jsonType))
            "PATCH" -> builder.patch((body?.toString() ?: "{}").toRequestBody(jsonType))
            "PUT" -> builder.put((body?.toString() ?: "{}").toRequestBody(jsonType))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = try { val errorJson = JSONObject(text); errorJson.optString("message").ifBlank { errorJson.optString("error").ifBlank { text } } } catch (_: Exception) { text }
                throw IOException(message.ifBlank { "Server error ${response.code}" })
            }
            return text
        }
    }

    suspend fun requestAsync(path: String, token: String? = null, method: String = "GET", body: JSONObject? = null, prefer: String? = null): String =
        withContext(Dispatchers.IO) { request(path, token, method, body, prefer) }

    suspend fun signIn(email: String, password: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
        JSONObject(request("/auth/v1/token?grant_type=password", method = "POST", body = body))
    }

    suspend fun recordLoginDevice(token: String) = withContext(Dispatchers.IO) {
        val model = (Build.MANUFACTURER + " " + Build.MODEL).trim().take(120)
        val body = JSONObject()
            .put("p_device_model", model)
            .put("p_android_version", Build.VERSION.RELEASE.take(40))
        request("/rest/v1/rpc/record_login_device", token, "POST", body, "return=minimal")
    }

    suspend fun sendSignupOtp(email: String, username: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("create_user", true)
            .put("data", JSONObject().put("username", username).put("full_name", username))
        request("/auth/v1/otp", method = "POST", body = body)
    }

    suspend fun verifySignupOtp(email: String, otp: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("token", otp).put("type", "email")
        JSONObject(request("/auth/v1/verify", method = "POST", body = body))
    }

    suspend fun loadRows(path: String, token: String): JSONArray = withContext(Dispatchers.IO) {
        JSONArray(request(path, token))
    }

    suspend fun rpc(name: String, token: String, args: JSONObject): String = withContext(Dispatchers.IO) {
        request("/rest/v1/rpc/$name", token, "POST", args)
    }

    suspend fun saveProfile(token: String, userId: String, name: String, uid: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("ff_name", name).put("ff_uid", uid)
        request("/rest/v1/profiles?id=eq.$userId", token, "PATCH", body, "return=minimal")
    }

    suspend fun savePushToken(token: String, userId: String, fcmToken: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("user_id", userId).put("fcm_token", fcmToken)
        request(
            "/rest/v1/push_subscriptions?on_conflict=user_id,fcm_token",
            token,
            "POST",
            body,
            "resolution=merge-duplicates,return=minimal"
        )
    }

    suspend fun deletePushToken(token: String, fcmToken: String) = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(fcmToken, "UTF-8")
        request("/rest/v1/push_subscriptions?fcm_token=eq.$encoded", token, "DELETE")
    }

    suspend fun uploadObject(bucket: String, path: String, bytes: ByteArray, mime: String, token: String) = withContext(Dispatchers.IO) {
        val encoded = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val req = Request.Builder().url("$BASE/storage/v1/object/$bucket/$encoded")
            .header("apikey", KEY).header("Authorization", "Bearer $token")
            .header("x-upsert", "false").put(bytes.toRequestBody(mime.toMediaType())).build()
        client.newCall(req).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(try { JSONObject(text).optString("message", text) } catch (_: Exception) { text })
            text
        }
    }

    suspend fun signedUrl(bucket: String, path: String, token: String): String = withContext(Dispatchers.IO) {
        val encoded = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val raw = request("/storage/v1/object/sign/$bucket/$encoded", token, "POST", JSONObject().put("expiresIn", 3600))
        val signed = JSONObject(raw).optString("signedURL")
        if (signed.startsWith("http")) signed else "$BASE/storage/v1$signed"
    }

    suspend fun refreshSession(refreshToken: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("refresh_token", refreshToken)
        JSONObject(request("/auth/v1/token?grant_type=refresh_token", method = "POST", body = body))
    }

    suspend fun sendPasswordReset(email: String) = withContext(Dispatchers.IO) {
        request("/auth/v1/recover?redirect_to=https%3A%2F%2Felite-ff-tournaments-nine.vercel.app%2Fuser.html", method = "POST", body = JSONObject().put("email", email))
    }

    suspend fun updatePassword(token: String, password: String) = withContext(Dispatchers.IO) {
        request("/auth/v1/user", token, "PUT", JSONObject().put("password", password))
    }

    suspend fun updateUsername(token: String, username: String) = withContext(Dispatchers.IO) {
        request("/auth/v1/user", token, "PUT", JSONObject().put("data", JSONObject().put("username", username)))
    }

    suspend fun updateAccount(token: String, userId: String, name: String, mobile: String, newEmail: String, newPassword: String) = withContext(Dispatchers.IO) {
        val cleanMobile = mobile.filter { it.isDigit() }
        if (cleanMobile.length != 10) throw IOException("Valid 10-digit mobile number enter karo.")
        val profileBody = JSONObject().put("mobile_number", cleanMobile)
        if (name.isNotBlank()) profileBody.put("display_name", name.trim())
        request("/rest/v1/profiles?id=eq.$userId", token, "PATCH", profileBody, "return=minimal")
        val body = JSONObject()
        if (name.isNotBlank()) body.put("data", JSONObject().put("display_name", name.trim()))
        if (newEmail.isNotBlank()) body.put("email", newEmail.trim())
        if (newPassword.isNotBlank()) body.put("password", newPassword)
        if (body.length() > 0) request("/auth/v1/user", token, "PUT", body)
    }

    suspend fun createZoxyOrder(token: String, amount: Double): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("amount", amount).put("api_version", "v1")
        JSONObject(request("/functions/v1/zoxy-payments/create-order", token, "POST", body))
    }

    suspend fun createUpiGatewayOrder(token: String, amount: Double): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("amount", amount)
        JSONObject(request("/functions/v1/esportix-upi-create-order", token, "POST", body))
    }

    suspend fun checkUpiGatewayOrder(token: String, orderId: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("order_id", orderId)
        JSONObject(request("/functions/v1/esportix-upi-check-status", token, "POST", body))
    }

    suspend fun zoxyOrderStatus(token: String, orderId: String): JSONObject = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(orderId, "UTF-8")
        JSONObject(request("/functions/v1/zoxy-payments/status?order_id=$encoded", token))
    }

    suspend fun sendSupportMessage(token: String, message: String, conversationId: String?): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("action", "send").put("message", message)
        if (!conversationId.isNullOrBlank()) body.put("conversation_id", conversationId)
        val request = Request.Builder()
            .url("$BASE/functions/v1/esportx-support-chat")
            .header("apikey", KEY)
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = try { JSONObject(text).optString("error", text) } catch (_: Exception) { text }
                throw IOException(detail.ifBlank { "Support message send nahi hua." })
            }
            JSONObject(text)
        }
    }
}

@Composable
private fun EsporTixApp(deepLink: String? = null, notificationTournamentId: String? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            android.widget.Toast.makeText(context, "ESPORTIX notifications enabled.", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            android.widget.Toast.makeText(context, "Notifications abhi OFF hain. Android Settings mein ESPORTIX notifications allow karo.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    // Android Keystore and encrypted SharedPreferences can block on some devices.
    // Never access them during composition on the UI thread; load the session on IO.
    var token by remember { mutableStateOf<String?>(null) }
    var userId by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var refreshToken by remember { mutableStateOf("") }
    var sessionLoaded by remember { mutableStateOf(false) }
    var showNativeSplash by remember { mutableStateOf(true) }
    var authMode by remember { mutableStateOf("LOGIN") }
    var signupOtpCode by remember { mutableStateOf("") }
    var signupOtpSent by remember { mutableStateOf(false) }
    var signupOtpBusy by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("HOME") }
    var matchModeFilter by remember { mutableStateOf("ALL") }
    var pendingTournamentId by remember { mutableStateOf<String?>(null) }
    var walletStartTab by remember { mutableStateOf("DEPOSIT") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wallet by remember { mutableStateOf("—") }
    var tournaments by remember { mutableStateOf(listOf<JSONObject>()) }
    var leaderboard by remember { mutableStateOf(listOf<JSONObject>()) }
    var ffName by remember { mutableStateOf("") }
    var ffUid by remember { mutableStateOf("") }
    var publicUid by remember { mutableStateOf("") }
    var canSetLegacyUsername by remember { mutableStateOf(false) }
    var playedMatches by remember { mutableIntStateOf(0) }
    var totalKills by remember { mutableIntStateOf(0) }
    var earnings by remember { mutableStateOf("₹0") }
    var totalDeposit by remember { mutableStateOf("₹0") }
    var unreadNotificationCount by remember { mutableIntStateOf(0) }
    var homeBanNotice by remember { mutableStateOf("") }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("") }
    var showNotificationsDisabledDialog by remember { mutableStateOf(false) }
    var notificationPromptDismissedThisRun by remember { mutableStateOf(false) }
    var showCommunityDialog by remember { mutableStateOf(false) }
    val notificationResumeTick = MainActivity.notificationResumeTick.intValue
    var emailInput by remember { mutableStateOf("") }
    var accountDisplayName by remember { mutableStateOf("") }
    var accountMobileNumber by remember { mutableStateOf("") }
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    // Return from the hosted UPI checkout directly into the native ESPORTIX app.
    LaunchedEffect(deepLink) {
        val returnUri = try { deepLink?.let { Uri.parse(it) } } catch (_: Exception) { null }
        if (returnUri?.scheme == "esportix" && returnUri.host == "payment" && returnUri.path == "/return") {
            page = "DEPOSIT"
            walletStartTab = "DEPOSIT"
        }
    }

    LaunchedEffect(Unit) {
        val session = withContext(Dispatchers.IO) {
            fun safeRead(key: String): String? = try {
                SecureSessionStore.get(context, key)
            } catch (error: Exception) {
                android.util.Log.e("ESPORTIX_SESSION", "Session read failed for $key", error)
                null
            }
            listOf(
                safeRead("access_token"),
                safeRead("user_id"),
                safeRead("email"),
                safeRead("refresh_token")
            )
        }
        token = session[0]
        userId = session[1].orEmpty()
        email = session[2].orEmpty()
        refreshToken = session[3].orEmpty()
        sessionLoaded = true
    }

    fun logout() {
        val activeToken = token
        if (!activeToken.isNullOrBlank()) {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { fcmToken ->
                scope.launch {
                    try { Backend.deletePushToken(activeToken, fcmToken) } catch (_: Exception) { }
                }
            }
        }
        SecureSessionStore.clear(context)
        token = null
        refreshToken = ""
        userId = ""
        email = ""
        usernameInput = ""
        canSetLegacyUsername = false
        page = "HOME"
    }

    fun loadAppData(activeToken: String, activeUserId: String) {
        scope.launch {
            busy = true
            message = ""
            try {
                val access = JSONObject(Backend.rpc("get_my_access_status", activeToken, JSONObject()))
                if (access.optBoolean("is_banned")) {
                    SecureSessionStore.clear(context)
                    token = null; refreshToken = ""; userId = ""; email = ""
                    message = "Account restricted: " + access.optString("reason", "Please contact ESPORTIX support.")
                    return@launch
                }
                val walletRows = Backend.loadRows("/rest/v1/wallets?select=balance&user_id=eq.$activeUserId&limit=1", activeToken)
                wallet = if (walletRows.length() > 0) "₹" + walletRows.getJSONObject(0).optDouble("balance", 0.0).let { String.format("%.2f", it) } else "₹0.00"
                val matches = Backend.loadRows("/rest/v1/tournaments?select=id,name,sport,description,entry_fee,prize_pool,max_teams,status,starts_at,cs_mode,image_url,per_kill,map_name,booyah_reward&order=starts_at.asc&limit=50", activeToken)
                tournaments = (0 until matches.length()).map { matches.getJSONObject(it) }
                try {
                    val authUser = JSONObject(Backend.request("/auth/v1/user", activeToken))
                    usernameInput = authUser.optJSONObject("user_metadata")?.optString("username").orEmpty()
                    val createdAt = authUser.optString("created_at")
                    canSetLegacyUsername = usernameInput.isBlank() &&
                        createdAt.take(19) < "2026-12-06T18:30:00"
                } catch (_: Exception) { canSetLegacyUsername = false }
                val profile = Backend.loadRows("/rest/v1/profiles?select=ff_name,ff_uid,public_uid&id=eq.$activeUserId&limit=1", activeToken)
                if (profile.length() > 0) {
                    val profileRow = profile.getJSONObject(0)
                    ffName = profileRow.optString("ff_name")
                    ffUid = profileRow.optString("ff_uid")
                    publicUid = profileRow.optString("public_uid")
                }
                // Optional account contact fields are loaded only when the account settings screen is opened.
                val results = Backend.loadRows("/rest/v1/player_match_results?select=kills,prize_amount&user_id=eq.$activeUserId&results_submitted=eq.true", activeToken)
                playedMatches = results.length()
                totalKills = 0
                var totalEarnings = 0.0
                for (i in 0 until results.length()) {
                    val row = results.getJSONObject(i)
                    totalKills += row.optInt("kills", 0)
                    totalEarnings += row.optDouble("prize_amount", 0.0)
                }
                earnings = "₹" + String.format("%.2f", totalEarnings)

                // Sum all approved deposits for a lifetime cumulative deposit total.
                val approvedDeposits = Backend.loadRows("/rest/v1/deposits?select=amount,paid_amount&user_id=eq.$activeUserId&status=eq.approved", activeToken)
                var depositTotal = 0.0
                for (i in 0 until approvedDeposits.length()) {
                    val row = approvedDeposits.getJSONObject(i)
                    depositTotal += if (row.has("paid_amount") && !row.isNull("paid_amount")) row.optDouble("paid_amount", 0.0) else row.optDouble("amount", 0.0)
                }
                totalDeposit = "₹" + String.format("%.2f", depositTotal)
                val ranks = Backend.loadRows("/rest/v1/leaderboard_winnings?select=user_id,player_name,player_uid,amount&limit=500", activeToken)
                leaderboard = (0 until ranks.length()).map { ranks.getJSONObject(it) }
                try {
                    val unread = Backend.loadRows("/rest/v1/user_notifications?select=id&user_id=eq.$activeUserId&read_at=is.null&limit=100", activeToken)
                    var count = unread.length()
                    try {
                        val bans = JSONArray(Backend.rpc("get_player_ban_announcements", activeToken, JSONObject()))
                        for (i in 0 until bans.length()) {
                            val item = bans.getJSONObject(i)
                            if (!item.optBoolean("is_read", false)) {
                                count++
                                if (homeBanNotice.isBlank()) {
                                    val name = item.optString("ff_name", item.optString("player_name", "Player"))
                                    val reason = item.optString("reason", "Tournament rules violation")
                                    homeBanNotice = "$name has been banned. Reason: $reason"
                                }
                            }
                        }
                    } catch (_: Exception) { }
                    unreadNotificationCount = count
                } catch (_: Exception) { unreadNotificationCount = 0 }
            } catch (e: Exception) {
                message = e.message ?: "Data load failed"
            } finally { busy = false }
        }
    }

    BackHandler(enabled = !token.isNullOrBlank() && page != "HOME" && !showNativeSplash) { page = "HOME" }

    // Show the onboarding prompt only once per installation. Users can still
    // enable notifications later from Android App Settings.
    LaunchedEffect(userId, notificationResumeTick, showNativeSplash, notificationPromptDismissedThisRun) {
        if (userId.isNotBlank() && !showNativeSplash && !notificationPromptDismissedThisRun) {
            delay(900)
            val prefs = context.getSharedPreferences("esportix_notification_prompt", Context.MODE_PRIVATE)
            val alreadyShown = prefs.getBoolean("permission_prompt_shown", false)
            val osNotificationsEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                Build.VERSION.SDK_INT < Build.VERSION_CODES.N || manager.areNotificationsEnabled()
            }
            if (!alreadyShown && !osNotificationsEnabled) {
                showNotificationsDisabledDialog = true
                prefs.edit().putBoolean("permission_prompt_shown", true).apply()
            }
        }
    }

    // Community invite appears whenever the signed-in app returns to the foreground.
    LaunchedEffect(userId, notificationResumeTick, showNativeSplash) {
        if (userId.isNotBlank() && !showNativeSplash) {
            delay(900)
            showCommunityDialog = true
        } else {
            showCommunityDialog = false
        }
    }

    if (showCommunityDialog && userId.isNotBlank() && !showNativeSplash) {
        Dialog(
            onDismissRequest = { showCommunityDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painterResource(com.elitefftournaments.app.R.drawable.ic_whatsapp_community),
                        contentDescription = "WhatsApp logo",
                        modifier = Modifier.size(64.dp)
                    )
                    Text("Join the Community", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
                    Text("Skills", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Never miss the latest tournaments, rewards & updates",
                        color = Muted,
                        fontSize = 14.sp
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF10251A)),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF20C866))
                    ) {
                        Button(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://whatsapp.com/channel/0029Vb9OwDe9mrGeEXQBOl0X")))
                                } catch (_: Exception) {
                                    android.widget.Toast.makeText(context, "WhatsApp channel open nahi ho saka.", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(7.dp).height(54.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF20C866), contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("JOIN NOW  →", fontWeight = FontWeight.Black, fontSize = 16.sp)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { showCommunityDialog = false }) {
                            Text("SKIP ALL", color = Muted, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { showCommunityDialog = false },
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("NEXT  →", fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }
    }

    if (showNotificationsDisabledDialog) {
        AlertDialog(
            onDismissRequest = {
                showNotificationsDisabledDialog = false
                notificationPromptDismissedThisRun = true
            },
            title = { Text("Turn on notifications", color = Gold, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Stay updated with ESPORTIX match reminders, tournament announcements, room details and wallet updates. Notifications are currently turned off for this app.",
                    color = Muted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showNotificationsDisabledDialog = false
                    notificationPromptDismissedThisRun = true
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        val settingsIntent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        try {
                            context.startActivity(settingsIntent)
                        } catch (_: Exception) {
                            val fallback = Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(fallback)
                        }
                    }
                }) {
                    Text("ENABLE NOTIFICATIONS", color = Gold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showNotificationsDisabledDialog = false
                    notificationPromptDismissedThisRun = true
                }) {
                    Text("NOT NOW", color = Muted)
                }
            },
            containerColor = Panel,
            titleContentColor = Gold,
            textContentColor = Muted
        )
    }

    LaunchedEffect(deepLink) {
        if (!deepLink.isNullOrBlank()) {
            try {
                val uri = Uri.parse(deepLink)
                if (uri.getQueryParameter("payment") == "return") {
                    page = "DEPOSIT"
                    message = "Payment page se ESPORTIX mein wapas aaye. Deposit status verify ho raha hai."
                }
                val params = (uri.fragment ?: "").split("&").mapNotNull { part ->
                    val pair = part.split("=", limit = 2)
                    if (pair.size == 2) Uri.decode(pair[0]) to Uri.decode(pair[1]) else null
                }.toMap()
                if (params["type"] == "recovery" && !params["access_token"].isNullOrBlank()) {
                    val recoveryAccess = params["access_token"].orEmpty()
                    val recoveryRefresh = params["refresh_token"].orEmpty()
                    val recoveredUser = JSONObject(Backend.requestAsync("/auth/v1/user", recoveryAccess))
                    token = recoveryAccess
                    refreshToken = recoveryRefresh
                    userId = recoveredUser.optString("id")
                    email = recoveredUser.optString("email")
                    authMode = "UPDATE_PASSWORD"
                    passwordInput = ""
                    confirmPasswordInput = ""
                    SecureSessionStore.save(context, mapOf("access_token" to token.orEmpty(), "refresh_token" to refreshToken, "user_id" to userId, "email" to email))
                    message = "Set your new password to finish account recovery."
                }
            } catch (e: Exception) {
                message = e.message ?: "Password recovery link is invalid or expired. Request a new link."
                authMode = "LOGIN"
            }
        }
    }

    LaunchedEffect(notificationTournamentId, token, userId) {
        val targetId = notificationTournamentId
        if (!targetId.isNullOrBlank() && !token.isNullOrBlank() && userId.isNotBlank()) {
            pendingTournamentId = targetId
            matchModeFilter = "ALL"
            page = "MATCHES"
        }
    }

    LaunchedEffect(sessionLoaded) {
        if (sessionLoaded) {
            delay(4350)
            showNativeSplash = false
        }
    }

    LaunchedEffect(Unit) {
        // Check as soon as the startup splash finishes so published updates
        // are offered on every fresh app launch, then recheck periodically.
        delay(1000)
        while (true) {
            availableUpdate = try { AppUpdateChecker.latest(BuildConfig.VERSION_CODE) } catch (_: Exception) { null }
            delay(15 * 60 * 1000L)
        }
    }

    // Refresh only the session restored at app startup. Do not run this again
    // immediately after a successful interactive login, or a transient refresh
    // failure can clear the freshly authenticated session and return to LOGIN.
    LaunchedEffect(sessionLoaded) {
        if (sessionLoaded && !token.isNullOrBlank() && refreshToken.isNotBlank()) {
            try {
                val refreshed = Backend.refreshSession(refreshToken)
                token = refreshed.optString("access_token", token)
                refreshToken = refreshed.optString("refresh_token", refreshToken)
                SecureSessionStore.save(context, mapOf("access_token" to token.orEmpty(), "refresh_token" to refreshToken))
            } catch (error: Exception) {
                android.util.Log.w("ESPORTIX_SESSION", "Startup session refresh failed; keeping current session until auth check", error)
                // Do not erase the saved session on a transient refresh/network failure.
            }
        }
    }

    LaunchedEffect(token, userId) {
        val activeToken = token
        val activeUserId = userId
        if (!activeToken.isNullOrBlank() && activeUserId.isNotBlank()) {
            loadAppData(activeToken, activeUserId)
            // Native app auto-sync: refresh wallet, tournament list and home stats
            // while signed in, without restarting the app or interrupting navigation.
            while (true) {
                delay(10_000L)
                if (token == activeToken && userId == activeUserId) {
                    loadAppData(activeToken, activeUserId)
                } else break
            }
        }
    }

    LaunchedEffect(token, userId, notificationResumeTick) {
        val activeToken = token
        val activeUserId = userId
        if (!activeToken.isNullOrBlank() && activeUserId.isNotBlank()) {
            try {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { fcmToken ->
                        if (token == activeToken && userId == activeUserId) {
                            scope.launch {
                                try {
                                    Backend.savePushToken(activeToken, activeUserId, fcmToken)
                                    android.util.Log.i("ESPORTIX_PUSH", "FCM token registration succeeded")
                                } catch (error: Exception) {
                                    android.util.Log.e("ESPORTIX_PUSH", "FCM token registration failed", error)
                                }
                            }
                        }
                    }
                    .addOnFailureListener { error ->
                        android.util.Log.e("ESPORTIX_PUSH", "FCM token retrieval failed", error)
                    }
            } catch (error: Exception) {
                android.util.Log.e("ESPORTIX_PUSH", "FCM setup failed", error)
            }
        }
    }

    LaunchedEffect(token, userId) {
        val activeToken = token
        val activeUserId = userId
        if (!activeToken.isNullOrBlank() && activeUserId.isNotBlank()) {
            while (true) {
                try {
                    val unread = Backend.loadRows("/rest/v1/user_notifications?select=id&user_id=eq.$activeUserId&read_at=is.null&limit=100", activeToken)
                    var count = unread.length()
                    try {
                        val bans = JSONArray(Backend.rpc("get_player_ban_announcements", activeToken, JSONObject()))
                        for (i in 0 until bans.length()) if (!bans.getJSONObject(i).optBoolean("is_read", false)) count++
                    } catch (_: Exception) { }
                    unreadNotificationCount = count
                } catch (_: Exception) { }
                delay(30_000)
            }
        } else {
            unreadNotificationCount = 0
            homeBanNotice = ""
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Gold, background = Color.White, surface = Color.White, onPrimary = Color.Black,
        onBackground = Color(0xFF171717), onSurface = Color(0xFF171717)
    )) {
        Surface(Modifier.fillMaxSize(), color = Black) {
            if (showNativeSplash) {
                NativeSplashScreen()
            } else if (authMode == "UPDATE_PASSWORD" && !token.isNullOrBlank()) {
                AuthScreen(
                    mode = authMode, email = email, username = usernameInput, password = passwordInput, confirmPassword = confirmPasswordInput,
                    otpCode = signupOtpCode, otpSent = false,
                    message = message, busy = busy, otpBusy = false,
                    onEmail = { }, onUsername = { }, onPassword = { passwordInput = it }, onConfirmPassword = { confirmPasswordInput = it }, onOtpCode = { },
                    onSendOtp = { }, onMode = { },
                    onSubmit = {
                        scope.launch {
                            busy = true; message = ""
                            try {
                                passwordValidationError(passwordInput)?.let { throw IOException(it) }
                                if (passwordInput != confirmPasswordInput) throw IOException("Passwords match nahi karte.")
                                Backend.updatePassword(token!!, passwordInput)
                                message = "Password updated successfully."
                                authMode = "LOGIN"
                                passwordInput = ""
                                confirmPasswordInput = ""
                                page = "HOME"
                            } catch (e: Exception) { message = e.message ?: "Password update failed." }
                            finally { busy = false }
                        }
                    }
                )
            } else if (token.isNullOrBlank() || userId.isBlank()) {
                AuthScreen(
                    mode = authMode, email = emailInput, username = usernameInput, password = passwordInput, confirmPassword = confirmPasswordInput,
                    otpCode = signupOtpCode, otpSent = signupOtpSent,
                    message = message, busy = busy, otpBusy = signupOtpBusy,
                    onEmail = { emailInput = it }, onUsername = { usernameInput = it }, onPassword = { passwordInput = it }, onConfirmPassword = { confirmPasswordInput = it }, onOtpCode = { signupOtpCode = it.filter(Char::isDigit).take(6) },
                    onSendOtp = {
                        if (!signupOtpBusy) scope.launch {
                            signupOtpBusy = true
                            signupOtpSent = false
                            signupOtpCode = ""
                            message = "Sending OTP..."
                            try {
                                val cleanUsername = usernameInput.trim()
                                if (!Regex("^[A-Za-z0-9_]{3,20}$").matches(cleanUsername)) throw IOException("Username 3-20 characters ka ho; sirf letters, numbers aur underscore (_) use karo.")
                                val cleanEmail = emailInput.trim().lowercase()
                                if (!cleanEmail.substringBefore("@").isNotBlank() || !cleanEmail.endsWith("@gmail.com")) throw IOException("Valid @gmail.com address enter karo.")
                                Backend.sendSignupOtp(cleanEmail, cleanUsername)
                                signupOtpSent = true
                                signupOtpCode = ""
                                message = "6-digit OTP tumhare Gmail par bhej diya gaya hai. Inbox/Spam check karo."
                            } catch (e: Exception) { message = e.message?.takeIf { it.isNotBlank() } ?: "OTP send nahi hua. Internet aur Gmail check karo." }
                            finally { signupOtpBusy = false }
                        }
                    },
                    onMode = { authMode = if (it == "SIGNUP") "SIGNUP" else if (it == "RESET") "RESET" else "LOGIN"; message = ""; confirmPasswordInput = ""; signupOtpCode = ""; signupOtpSent = false; signupOtpBusy = false },
                    onSubmit = {
                        scope.launch {
                            busy = true; message = ""
                            try {
                                if (authMode == "RESET") {
                                    Backend.sendPasswordReset(emailInput.trim())
                                    message = "Password reset email sent. Open the link on this phone to set a new password."
                                    return@launch
                                }
                                if (authMode == "SIGNUP") {
                                    if (!signupOtpSent) throw IOException("Pehle SEND OTP dabao aur Gmail verify karo.")
                                    if (!Regex("^\\d{6}$").matches(signupOtpCode)) throw IOException("6-digit OTP enter karo.")
                                    val cleanUsername = usernameInput.trim()
                                    if (!Regex("^[A-Za-z0-9_]{3,20}$").matches(cleanUsername)) throw IOException("Username 3-20 characters ka ho; sirf letters, numbers aur underscore (_) use karo.")
                                    passwordValidationError(passwordInput)?.let { throw IOException(it) }
                                    if (passwordInput != confirmPasswordInput) throw IOException("Passwords match nahi karte.")
                                }
                                val result = if (authMode == "LOGIN") {
                                    Backend.signIn(emailInput.trim(), passwordInput)
                                } else {
                                    val verified = Backend.verifySignupOtp(emailInput.trim().lowercase(), signupOtpCode)
                                    val verifiedAccess = verified.optString("access_token")
                                    if (verifiedAccess.isBlank()) throw IOException("OTP verify nahi hua. OTP dobara check karo.")
                                    Backend.updatePassword(verifiedAccess, passwordInput)
                                    verified
                                }
                                val access = result.optString("access_token")
                                val user = result.optJSONObject("user")
                                if (access.isBlank() || user == null) {
                                    message = "Account created. Email verification/session response check karein, phir login karein."
                                } else {
                                    val accessCheck = try { JSONObject(Backend.rpc("get_my_access_status", access, JSONObject())) } catch (_: Exception) { JSONObject().put("allowed", true) }
                                    if (accessCheck.optBoolean("is_banned")) {
                                        message = "Account restricted: " + accessCheck.optString("reason", "Please contact support.")
                                    } else {
                                        token = access
                                        refreshToken = result.optString("refresh_token")
                                        userId = user.optString("id")
                                        try { Backend.recordLoginDevice(access) } catch (_: Exception) { }
                                        email = user.optString("email", emailInput.trim())
                                        usernameInput = user.optJSONObject("user_metadata")?.optString("username").orEmpty()
                                        val createdAt = user.optString("created_at")
                                        canSetLegacyUsername = usernameInput.isBlank() &&
                                            createdAt.take(19) < "2026-12-06T18:30:00"
                                        SecureSessionStore.save(context, mapOf("access_token" to token.orEmpty(), "refresh_token" to refreshToken, "user_id" to userId, "email" to email))
                                    }
                                }
                            } catch (e: Exception) { message = e.message ?: "Authentication failed" }
                            finally { busy = false }
                        }
                    }
                )
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    if (page == "HOME") {
                        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { page = "PROFILE" }, contentPadding = PaddingValues(4.dp)) {
                                Text("👤", color = Color(0xFF171717), fontSize = 25.sp)
                            }
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                Text(usernameInput.ifBlank { "ESPORTIX PLAYER" }, color = Color(0xFF171717), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("Welcome back", color = Muted, fontSize = 9.sp)
                            }
                            TextButton(onClick = { page = "NOTIFICATIONS" }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)) {
                                Box {
                                    Text("🔔", color = Color(0xFF171717), fontSize = 19.sp)
                                    if (unreadNotificationCount > 0) {
                                        Box(Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-3).dp).background(Color(0xFFE53935), RoundedCornerShape(20.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                                            Text(if (unreadNotificationCount > 9) "9+" else unreadNotificationCount.toString(), color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black)
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White).border(1.dp, Color(0xFFE0E0E0), RoundedCornerShape(24.dp)).clickable { page = "WALLET" }.padding(start = 10.dp, end = 5.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(wallet, color = Color(0xFF171717), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(7.dp))
                                Box(Modifier.size(27.dp).background(Color(0xFF16A889), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                                    Text("+", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else if (page != "DEPOSIT") {
                        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(com.elitefftournaments.app.R.drawable.ic_launcher), contentDescription = "ESPORTIX", modifier = Modifier.size(38.dp).padding(end = 8.dp))
                            Column(Modifier.weight(1f)) {
                                Text("ESPORTIX", color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                Text("OFFICIAL TOURNAMENT ARENA", color = Muted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                            }
                            TextButton(onClick = { page = "NOTIFICATIONS" }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                                Text("🔔", color = Gold, fontSize = 18.sp)
                            }
                        }
                    }
                    if (message.isNotBlank()) {
                        Dialog(onDismissRequest = { message = "" }) {
                            Card(Modifier.fillMaxWidth().padding(horizontal = 24.dp).offset(y = 52.dp), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("ESPORTIX", color = Color(0xFF171717), fontWeight = FontWeight.Black)
                                    Text(message, color = Color(0xFF444444), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 13.sp)
                                    TextButton(onClick = { message = "" }) { Text("OK", color = Color(0xFF2864D8)) }
                                }
                            }
                        }
                    }
                    when (page) {
                        "HOME" -> HomeScreen(wallet, tournaments.count { it.optString("status", "").lowercase() in listOf("open", "upcoming", "registration_open") }, homeBanNotice, onNavigate = {
                            if (it.startsWith("MATCHES_")) { matchModeFilter = it.substringAfter("MATCHES_"); page = "MATCHES" }
                            else { if (it == "MATCHES") matchModeFilter = "ALL"; page = it }
                        })
                        "MATCHES" -> MatchesScreen(tournaments, busy, token!!, userId, ffName, ffUid, matchModeFilter, pendingTournamentId, onTournamentOpened = { pendingTournamentId = null }, onRefresh = { loadAppData(token!!, userId) }, onJoin = { tournamentId, slot ->
                            val resultText = Backend.rpc("join_tournament_with_wallet", token!!,
                                JSONObject().put("p_tournament_id", tournamentId).put("p_slot_number", slot))
                            val resultJson = try {
                                val arr = JSONArray(resultText)
                                if (arr.length() > 0) arr.getJSONObject(0) else JSONObject()
                            } catch (_: Exception) { JSONObject(resultText) }
                            loadAppData(token!!, userId)
                            "Payment successful! ₹${resultJson.optDouble("charged", 0.0)} charged. Slot ${resultJson.optInt("slot_number", slot)} · ${resultJson.optString("team_status", "confirmed").uppercase()}"
                        })
                        "WALLET", "DEPOSIT", "WITHDRAW" -> WalletScreen(token!!, userId, wallet, initialTab = when (page) { "DEPOSIT" -> "DEPOSIT"; "WITHDRAW" -> "WITHDRAW"; else -> "OVERVIEW" }, onRefresh = { loadAppData(token!!, userId) }, onStatus = { message = it }, onBack = { page = "HOME" })
                        "TOP" -> LeaderboardScreen(leaderboard, onRefresh = { loadAppData(token!!, userId) })
                        "MY_MATCHES" -> MyTournamentsScreen(token!!, userId)
                        "NOTIFICATIONS" -> NotificationsScreen(token!!, userId, onOpenTournament = { id -> pendingTournamentId = id; page = "MATCHES" })
                        "EARN" -> EarnScreen(userId, onInvite = { page = "INVITE_FRIENDS" }, onWatchEarn = { page = "WATCH_EARN" })
                        "INVITE_FRIENDS" -> InviteFriendsScreen(token!!, userId, onBack = { page = "EARN" })
                        "WATCH_EARN" -> WatchEarnScreen(onBack = { page = "EARN" })
                        "SUPPORT" -> SupportScreen(token!!, userId)
                        "TERMS" -> TermsScreen()
                        "PROFILE" -> PlayerProfileScreen(
                            email = email, username = usernameInput, canSetUsername = canSetLegacyUsername,
                            userId = userId, publicUid = publicUid, balance = wallet,
                            played = playedMatches, kills = totalKills, earnings = earnings, totalDeposit = totalDeposit,
                            onSetUsername = { requestedUsername ->
                                scope.launch {
                                    val cleanUsername = requestedUsername.trim()
                                    if (!Regex("^[A-Za-z0-9_]{3,20}$").matches(cleanUsername)) {
                                        android.widget.Toast.makeText(context, "Username 3-20 characters ka ho; letters, numbers aur underscore use karo.", android.widget.Toast.LENGTH_LONG).show()
                                    } else {
                                        try {
                                            Backend.updateUsername(token!!, cleanUsername)
                                            usernameInput = cleanUsername
                                            canSetLegacyUsername = false
                                            android.widget.Toast.makeText(context, "Username saved. Ab change nahi hoga.", android.widget.Toast.LENGTH_LONG).show()
                                        } catch (e: Exception) {
                                            android.widget.Toast.makeText(context, e.message ?: "Username save nahi hua.", android.widget.Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            },
                            onSettings = { page = "SETTINGS" },
                            onSupport = { page = "SUPPORT" }, onTerms = { page = "TERMS" }, onContact = { page = "CONTACT" },
                            onMyMatches = { page = "MY_MATCHES" },
                            onNotifications = { page = "NOTIFICATIONS" },
                            onLogout = { logout() }
                        )
                        "SETTINGS" -> AccountSettingsScreen(email = email, initialName = accountDisplayName, initialMobile = accountMobileNumber, onBack = { page = "PROFILE" }, onSave = { accountName, mobileNumber, newEmail, newPassword ->
                            scope.launch {
                                busy = true; message = ""
                                try {
                                    if (newEmail.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail.trim()).matches()) throw IOException("Valid email address enter karo.")
                                    if (newPassword.isNotBlank()) passwordValidationError(newPassword)?.let { throw IOException(it) }
                                    Backend.updateAccount(token!!, userId, accountName, mobileNumber, newEmail, newPassword)
                                    accountDisplayName = accountName
                                    accountMobileNumber = mobileNumber.filter { it.isDigit() }
                                    message = when {
                                        newEmail.isNotBlank() && newPassword.isNotBlank() -> "Account update request sent. Email change ke liye confirmation link check karo; password updated."
                                        newEmail.isNotBlank() -> "Email change confirmation link bhej diya gaya hai. Inbox check karo."
                                        newPassword.isNotBlank() -> "Password successfully update ho gaya."
                                        else -> "Account name successfully update ho gaya."
                                    }
                                    if (newEmail.isNotBlank()) { email = newEmail.trim(); SecureSessionStore.save(context, mapOf("email" to email)) }
                                } catch (e: Exception) { message = e.message ?: "Account update failed." }
                                finally { busy = false }
                            }
                        })
                        "MY_PROFILE" -> AccountSettingsScreen(email = email, initialName = accountDisplayName, initialMobile = accountMobileNumber, onBack = { page = "PROFILE" }, onSave = { accountName, mobileNumber, newEmail, newPassword ->
                            scope.launch {
                                busy = true; message = ""
                                try {
                                    if (newEmail.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail.trim()).matches()) throw IOException("Valid email address enter karo.")
                                    if (newPassword.isNotBlank()) passwordValidationError(newPassword)?.let { throw IOException(it) }
                                    Backend.updateAccount(token!!, userId, accountName, mobileNumber, newEmail, newPassword)
                                    accountDisplayName = accountName
                                    accountMobileNumber = mobileNumber.filter { it.isDigit() }
                                    message = when {
                                        newEmail.isNotBlank() && newPassword.isNotBlank() -> "Account update request sent. Email change ke liye confirmation link check karo; password updated."
                                        newEmail.isNotBlank() -> "Email change confirmation link bhej diya gaya hai. Inbox check karo."
                                        newPassword.isNotBlank() -> "Password successfully update ho gaya."
                                        else -> "Account name successfully update ho gaya."
                                    }
                                    if (newEmail.isNotBlank()) { email = newEmail.trim(); SecureSessionStore.save(context, mapOf("email" to email)) }
                                } catch (e: Exception) { message = e.message ?: "Account update failed." }
                                finally { busy = false }
                            }
                        })
                        else -> ProfileLandingScreen(onMyProfile = { page = "SETTINGS" }, onLogout = { logout() })
                    }
                    if (page != "DEPOSIT" && page != "WITHDRAW") {
                        NativeBottomNav(page) { if (it == "MATCHES") matchModeFilter = "ALL"; page = it }
                    }
                }
            }
            availableUpdate?.let { update ->
                AlertDialog(
                    onDismissRequest = { if (!updateDownloading) availableUpdate = null },
                    containerColor = Panel,
                    title = { Text("ESPORTIX UPDATE AVAILABLE", color = Gold, fontWeight = FontWeight.Black) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("New version ${update.versionName} is ready.", color = Color.White)
                            Text("App update file automatically download karegi. Aapka account, wallet aur tournament data safe rahega.", color = Muted, fontSize = 12.sp)
                            if (updateDownloading) {
                                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
                                Text("Downloading update… Please wait.", color = Gold, fontSize = 11.sp)
                            }
                            if (updateMessage.isNotBlank()) Text(updateMessage, color = Color(0xFFFF7777), fontSize = 11.sp)
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !updateDownloading, onClick = {
                            if (android.os.Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                                val settingsIntent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                                context.startActivity(settingsIntent)
                            } else {
                                scope.launch {
                                    updateDownloading = true
                                    updateMessage = ""
                                    try {
                                        val apk = AppUpdateChecker.download(context, update)
                                        AppUpdateChecker.install(context, apk)
                                    } catch (e: Exception) {
                                        updateMessage = e.message ?: "Update install start nahi ho saka."
                                    } finally { updateDownloading = false }
                                }
                            }
                        }) { Text(if (updateDownloading) "DOWNLOADING…" else "UPDATE NOW", color = Gold, fontWeight = FontWeight.Black) }
                    },
                    dismissButton = {
                        TextButton(enabled = !updateDownloading, onClick = { availableUpdate = null; updateMessage = "" }) { Text("LATER", color = Muted) }
                    }
                )
            }
        }
    }
}


@Composable
private fun CrashDiagnosticScreen(report: String, onClear: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF101010)).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ESPORTIX STARTUP CRASH REPORT", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Text("Yeh report app ke pichhle crash ka exact exception dikhati hai. Is screen ka screenshot ya copied text support ko bhej sakte ho.", color = Color.White, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1D1D1D))) {
            Text(report, color = Color(0xFFE8E8E8), fontSize = 9.sp, modifier = Modifier.fillMaxWidth().padding(10.dp))
        }
        Button(
            onClick = onClear,
            modifier = Modifier.fillMaxWidth()
        ) { Text("CLOSE REPORT") }
    }
}

@Composable
private fun NativeSplashScreen() {
    val assembly = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        assembly.animateTo(
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = 2100,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            )
        )
    }
    val progress = assembly.value
    val travel = with(androidx.compose.ui.platform.LocalDensity.current) { 150.dp.toPx() * (1f - progress) }
    val coreAlpha = ((progress - 0.35f) / 0.45f).coerceIn(0f, 1f)
    val logoAlpha = ((progress - 0.48f) / 0.42f).coerceIn(0f, 1f)
    val glow = rememberInfiniteTransition(label = "eagle-glow")
    val glowAlpha by glow.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.62f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "eagle-glow-pulse"
    )

    Box(
        Modifier.fillMaxSize().background(
            androidx.compose.ui.graphics.Brush.radialGradient(
                colors = listOf(Color(0xFF332400), Color(0xFF111111), Color(0xFF050505)),
                radius = 1050f
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(width = 310.dp, height = 154.dp),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        color = Gold.copy(alpha = glowAlpha * progress),
                        radius = size.minDimension * 0.43f,
                        center = c,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painterResource(com.elitefftournaments.app.R.drawable.esportix_eagle_left),
                        contentDescription = null,
                        modifier = Modifier.size(width = 155.dp, height = 137.dp).graphicsLayer {
                            translationX = -travel
                            rotationZ = -5f * (1f - progress)
                            alpha = progress.coerceIn(0f, 1f)
                        }
                    )
                    Image(
                        painterResource(com.elitefftournaments.app.R.drawable.esportix_eagle_right),
                        contentDescription = null,
                        modifier = Modifier.size(width = 155.dp, height = 137.dp).graphicsLayer {
                            translationX = travel
                            rotationZ = 5f * (1f - progress)
                            alpha = progress.coerceIn(0f, 1f)
                        }
                    )
                }
                Image(
                    painterResource(com.elitefftournaments.app.R.drawable.esportix_eagle_core),
                    contentDescription = null,
                    modifier = Modifier.size(width = 62.dp, height = 56.dp).graphicsLayer {
                        alpha = coreAlpha
                        scaleX = 0.72f + 0.28f * coreAlpha
                        scaleY = 0.72f + 0.28f * coreAlpha
                    }
                )
            }
            Image(
                painterResource(com.elitefftournaments.app.R.drawable.ic_launcher),
                contentDescription = "ESPORTIX logo",
                modifier = Modifier.size(104.dp).graphicsLayer {
                    alpha = logoAlpha
                    scaleX = 0.78f + 0.22f * logoAlpha
                    scaleY = 0.78f + 0.22f * logoAlpha
                }
            )
            Text(
                "ESPORTIX",
                color = Color(0xFFFFE083),
                fontSize = 30.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 8.sp,
                modifier = Modifier.padding(top = 16.dp).graphicsLayer {
                    alpha = logoAlpha
                    translationY = (1f - logoAlpha) * 12.dp.toPx()
                }
            )
            Text(
                "PLAY  ·  COMPETE  ·  WIN",
                color = Color(0xFFC4B994),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                modifier = Modifier.padding(top = 9.dp).graphicsLayer { alpha = logoAlpha }
            )
            Box(
                Modifier.padding(top = 24.dp).width(150.dp).height(2.dp)
                    .graphicsLayer { scaleX = logoAlpha; alpha = logoAlpha }
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(Color.Transparent, Color(0xFFFFF0A3), Gold, Color(0xFFFFF0A3), Color.Transparent)
                        )
                    )
            )
        }
    }
}

@Composable
private fun AuthScreen(mode: String, email: String, username: String, password: String, confirmPassword: String, otpCode: String, otpSent: Boolean, message: String, busy: Boolean, otpBusy: Boolean,
                       onEmail: (String) -> Unit, onUsername: (String) -> Unit, onPassword: (String) -> Unit, onConfirmPassword: (String) -> Unit, onOtpCode: (String) -> Unit, onSendOtp: () -> Unit, onMode: (String) -> Unit, onSubmit: () -> Unit) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.Black,
        unfocusedTextColor = Color.Black,
        focusedLabelColor = Color.Black,
        unfocusedLabelColor = Color.Black,
        cursorColor = Gold,
        focusedBorderColor = Gold,
        unfocusedBorderColor = Color.Black
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(painterResource(com.elitefftournaments.app.R.drawable.ic_launcher), contentDescription = "ESPORTIX logo", modifier = Modifier.size(86.dp))
            Text("ESPORTIX", color = Gold, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp, modifier = Modifier.padding(top = 12.dp))
            Text("THE NEXT LEVEL OF MOBILE ESPORTS", color = Color.Black, fontSize = 9.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 7.dp, bottom = 25.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().border(1.5.dp, Gold, RoundedCornerShape(24.dp))
            ) {
                // Keep a single vertical scroll owner to avoid Compose infinite-height crashes.
                Column(Modifier.imePadding().padding(22.dp)) {
                    Text("PLAYER ACCOUNT", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text(when (mode) { "LOGIN" -> "WELCOME BACK"; "RESET" -> "RESET PASSWORD"; else -> "CREATE ACCOUNT" }, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 5.dp))
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(email, onEmail, Modifier.fillMaxWidth(), label = { Text("Gmail") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), colors = fieldColors)
                    if (mode == "SIGNUP") {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(username, onUsername, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true, colors = fieldColors)
                        Button(onClick = onSendOtp, enabled = !otpBusy, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                            Text(if (otpBusy) "SENDING OTP…" else "SEND OTP", fontWeight = FontWeight.Black)
                        }
                        if (otpSent) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(otpCode, onOtpCode, Modifier.fillMaxWidth(), label = { Text("Enter 6-digit OTP") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors)
                        }
                        if (message.isNotBlank()) {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                                Text(message, color = Color.Black, fontSize = 11.sp, modifier = Modifier.padding(11.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (mode != "RESET") OutlinedTextField(password, onPassword, Modifier.fillMaxWidth(), label = { Text(if (mode == "UPDATE_PASSWORD") "New password" else "Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors)
                    if (mode == "UPDATE_PASSWORD" || mode == "SIGNUP") {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(confirmPassword, onConfirmPassword, Modifier.fillMaxWidth(), label = { Text(if (mode == "UPDATE_PASSWORD") "Confirm new password" else "Confirm password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors)
                    }
                    if (message.isNotBlank() && mode != "SIGNUP") {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                            Text(message, color = Color.Black, fontSize = 11.sp, modifier = Modifier.padding(11.dp))
                        }
                    }
                    Button(onClick = onSubmit, enabled = !busy && email.isNotBlank() && (mode == "RESET" || password.isNotBlank()) && ((mode != "UPDATE_PASSWORD" && mode != "SIGNUP") || confirmPassword.isNotBlank()), modifier = Modifier.fillMaxWidth().padding(top = 18.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                        Text(if (busy) "PLEASE WAIT…" else if (mode == "LOGIN") "LOGIN" else if (mode == "RESET") "SEND RESET EMAIL" else if (mode == "UPDATE_PASSWORD") "UPDATE PASSWORD" else "CREATE ACCOUNT", fontWeight = FontWeight.Black)
                    }
                    if (mode != "UPDATE_PASSWORD") {
                        TextButton(onClick = { onMode(if (mode == "LOGIN") "SIGNUP" else "LOGIN") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (mode == "LOGIN") "NEW HERE?  CREATE ACCOUNT" else "BACK TO LOGIN", color = Gold)
                        }
                        if (mode == "LOGIN") TextButton(onClick = { onMode("RESET") }, modifier = Modifier.fillMaxWidth()) { Text("Forgot password?", color = Color.Black, fontSize = 11.sp) }
                    }
                }
            }
            Text("SECURE LOGIN  ·  FAIR PLAY  ·  COMPETE TO WIN", color = Color.Black, fontSize = 8.sp, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 22.dp))
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.HomeScreen(wallet: String, matchCount: Int, banNotice: String, onNavigate: (String) -> Unit) {
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 15.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.fillMaxWidth().background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(Color.White, Color(0xFFF8F8F8), Color(0xFFF1F3F5))
                        )
                    ).padding(19.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painterResource(com.elitefftournaments.app.R.drawable.ic_launcher),
                            contentDescription = "ESPORTIX logo",
                            modifier = Modifier.size(76.dp)
                        )
                        Column(Modifier.padding(start = 13.dp)) {
                            Text("ESPORTIX", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 1.8.sp)
                            Text("OFFICIAL TOURNAMENT ARENA", color = Muted, fontSize = 9.sp, letterSpacing = 1.1.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                    Text("Welcome to ESPORTIX", color = Gold, fontSize = 25.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 19.dp))
                    Text(
                        "Play tournaments, compete with players and manage your wallet easily.",
                        color = Color(0xFF666666), fontSize = 12.sp, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 7.dp)
                    )
                }
            }
        }
        if (banNotice.isNotBlank()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF241800)), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFFA16207), RoundedCornerShape(12.dp))) {
                    Column(Modifier.padding(14.dp)) {
                        Text("🚫 PLAYER BAN NOTICE", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        Text(banNotice, color = Color(0xFFFFE08A), fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                HomeQuickAction("🏆", "Matches", Modifier.weight(1f)) { onNavigate("MATCHES") }
                HomeQuickAction("🎁", "My Wallet", Modifier.weight(1f)) { onNavigate("WALLET") }
                HomeQuickAction("👑", "Top Players", Modifier.weight(1f)) { onNavigate("TOP") }
            }
        }
        item {
            Text("GAME MODES", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = .4.sp)
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GameModeTile("BATTLE ROYALE", "BR TOURNAMENTS", com.elitefftournaments.app.R.drawable.battle_royale, Modifier.weight(1f)) { onNavigate("MATCHES_BR") }
                GameModeTile("CLASH SQUAD", "CS TOURNAMENTS", com.elitefftournaments.app.R.drawable.clash_squad, Modifier.weight(1f)) { onNavigate("MATCHES_CS") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GameModeTile("LONE WOLF", "1V1 BATTLES", com.elitefftournaments.app.R.drawable.lone_wolf, Modifier.weight(1f)) { onNavigate("MATCHES_LONE_WOLF") }
                GameModeTile("BR SURVIVAL", "SURVIVAL MATCHES", com.elitefftournaments.app.R.drawable.br_survival, Modifier.weight(1f)) { onNavigate("MATCHES_BR") }
            }
        }
        item {
            GameModeTile("CS ARENA", "SQUAD BATTLES", com.elitefftournaments.app.R.drawable.cs_arena, Modifier.fillMaxWidth()) { onNavigate("MATCHES_CS") }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(15.dp)) {
                    Text("ESPORTIX  ·  PLAY  COMPETE  WIN", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Text("Fair play • Secure payments • Competitive tournaments", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
}

@Composable
private fun HomeQuickAction(icon: String, title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.height(82.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F6F8)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(icon, fontSize = 22.sp)
            Text(title, color = Color(0xFF171717), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

@Composable
private fun GameModeTile(title: String, subtitle: String, imageRes: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.height(145.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151515)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Box(Modifier.fillMaxSize()) {
            Image(
                painterResource(imageRes),
                contentDescription = title,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0x22000000), Color(0xF0000000))
                    )
                )
            )
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp)) {
                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Text(subtitle, color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

private data class TournamentModePresentation(
    val banner: String, val type: String, val version: String, val match: String, val poster: Int
)

private fun tournamentPresentation(modeValue: String): TournamentModePresentation {
    return when (modeValue.lowercase()) {
        "br_solo" -> TournamentModePresentation("BATTLE ROYALE", "SOLO", "BATTLE ROYALE", "Solo vs Solo Battle Royale", com.elitefftournaments.app.R.drawable.battle_royale)
        "br_duo" -> TournamentModePresentation("BATTLE ROYALE", "DUO", "BATTLE ROYALE", "Duo vs Duo Battle Royale", com.elitefftournaments.app.R.drawable.battle_royale)
        "br_squad" -> TournamentModePresentation("BATTLE ROYALE", "SQUAD", "BATTLE ROYALE", "Squad vs Squad Battle Royale", com.elitefftournaments.app.R.drawable.battle_royale)
        "cs_1v1" -> TournamentModePresentation("CLASH SQUAD", "1 VS 1", "CLASH SQUAD", "1v1 Clash Squad", com.elitefftournaments.app.R.drawable.clash_squad)
        "cs_2v2" -> TournamentModePresentation("CLASH SQUAD", "2 VS 2", "CLASH SQUAD", "2v2 Clash Squad", com.elitefftournaments.app.R.drawable.clash_squad)
        "cs_4v4" -> TournamentModePresentation("CLASH SQUAD", "4 VS 4", "CLASH SQUAD", "4v4 Clash Squad", com.elitefftournaments.app.R.drawable.clash_squad)
        else -> TournamentModePresentation("LONE WOLF", "1 VS 1", "LONE WOLF", "Lone Wolf Battle", com.elitefftournaments.app.R.drawable.lone_wolf)
    }
}

private fun tournamentMatchNumber(id: String): String {
    val unsignedHash = Integer.toUnsignedLong(id.hashCode())
    return (10000L + unsignedHash % 90000L).toString()
}

@Composable
private fun TournamentPoster(mode: String) {
    val presentation = tournamentPresentation(mode)
    Image(
        painterResource(presentation.poster),
        contentDescription = presentation.banner,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun TournamentUploadedImage(url: String, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = url) {
        value = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url).get().build()
                OkHttpClient().newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.byteStream()?.use { BitmapFactory.decodeStream(it) } else null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Tournament poster",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MatchesScreen(
    matches: List<JSONObject>, busy: Boolean, token: String, userId: String, playerName: String, playerUid: String, modeFilter: String,
    openTournamentId: String?, onTournamentOpened: () -> Unit,
    onRefresh: () -> Unit, onJoin: suspend (String, Int) -> String
) {
    var selectedMatch by remember { mutableStateOf<JSONObject?>(null) }
    var totalSlots by remember { mutableIntStateOf(0) }
    var occupiedSlots by remember { mutableStateOf(setOf<Int>()) }
    var selectedSlot by remember { mutableIntStateOf(0) }
    var joinedPlayers by remember { mutableStateOf(listOf<JSONObject>()) }
    var teams by remember { mutableStateOf(listOf<JSONObject>()) }
    var results by remember { mutableStateOf(listOf<JSONObject>()) }
    var room by remember { mutableStateOf<JSONObject?>(null) }
    var roomLoadError by remember { mutableStateOf("") }
    var roomPaymentVerified by remember { mutableStateOf(false) }
    var registered by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }
    var rulesAccepted by remember { mutableStateOf(false) }
    var ffNameConfirmation by remember { mutableStateOf("") }
    var detailMessage by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("UPCOMING") }
    var playerCounts by remember { mutableStateOf(mapOf<String, Int>()) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun capacity(mode: String): Int = when (mode.lowercase()) {
        "cs_2v2", "br_duo" -> 2
        "cs_4v4", "br_squad" -> 4
        else -> 1
    }
    val activeJoinedPlayers = joinedPlayers.filter {
        it.optString("user_id").isNotBlank() &&
            it.optString("status").lowercase() !in listOf("cancelled", "rejected", "removed", "deleted")
    }
    // The database RPC is the single source of truth for occupied slot numbers.
    // Do not reconstruct global slots from team labels in the Android client.
    val effectiveOccupiedSlots = occupiedSlots
    val joinedCount = maxOf(occupiedSlots.size, activeJoinedPlayers.distinctBy { it.optString("user_id") }.size)

    fun upcoming(m: JSONObject) = m.optString("status").lowercase() in listOf("open", "upcoming", "registration_open")
    fun ongoing(m: JSONObject) = m.optString("status").lowercase() in listOf("ongoing", "live", "started")
    fun complete(m: JSONObject) = m.optString("status").lowercase() in listOf("complete", "completed", "finished")
    fun date(value: String): String = try {
        val formatter = java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy · hh:mm a", java.util.Locale("en", "IN"))
        java.time.OffsetDateTime.parse(value)
            .atZoneSameInstant(java.time.ZoneId.systemDefault())
            .format(formatter)
    } catch (_: Exception) { try {
        java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy · hh:mm a", java.util.Locale("en", "IN")))
    } catch (_: Exception) { value.ifBlank { "Time unavailable" } } }

    suspend fun loadDetails(m: JSONObject, preserveSelection: Boolean = false) {
        loading = true
        detailMessage = ""
        if (!preserveSelection) {
            selectedSlot = 0
            rulesAccepted = false
            ffNameConfirmation = ""
        }
        joinedPlayers = emptyList()
        teams = emptyList()
        results = emptyList()
        room = null
        roomLoadError = ""
        roomPaymentVerified = false
        registered = false
        try {
            val id = m.optString("id")
            val raw = Backend.rpc("get_tournament_slot_status", token, JSONObject().put("p_tournament_id", id))
            val status = try { val arr = JSONArray(raw); if (arr.length() > 0) arr.getJSONObject(0) else JSONObject() } catch (_: Exception) { JSONObject(raw) }
            val mode = m.optString("sport").lowercase()
            val cap = capacity(mode)
            totalSlots = if (mode.startsWith("cs_") || mode == "lone_wolf") cap * 2
                else status.optInt("total_slots", m.optInt("max_teams", 0) * cap)
            val occupied = status.optJSONArray("occupied_slots")
            occupiedSlots = if (occupied == null) emptySet() else (0 until occupied.length()).mapNotNull { occupied.optInt(it).takeIf { v -> v > 0 } }.toSet()
            registered = status.optBoolean("is_registered")
            val rows = Backend.loadRows("/rest/v1/players?select=id,team_id,user_id,name,uid,slot_number,status&tournament_id=eq." + id + "&order=slot_number.asc", token)
            joinedPlayers = (0 until rows.length()).map { rows.getJSONObject(it) }
            playerCounts = playerCounts + (id to joinedPlayers.count {
                it.optString("user_id").isNotBlank() &&
                    it.optString("status").lowercase() !in listOf("cancelled", "rejected", "removed", "deleted")
            })
            val teamRows = Backend.loadRows("/rest/v1/teams?select=id,name,created_at&tournament_id=eq." + id + "&order=created_at.asc", token)
            teams = (0 until teamRows.length()).map { teamRows.getJSONObject(it) }
            registered = registered || joinedPlayers.any { it.optString("user_id") == userId }
            // Verify this exact player's own entry-fee debit before showing room credentials.
            val myPlayerRow = joinedPlayers.firstOrNull {
                it.optString("user_id") == userId &&
                    it.optString("status").lowercase() !in listOf("cancelled", "rejected", "removed", "deleted")
            }
            if (myPlayerRow != null) {
                try {
                    val paymentRows = Backend.loadRows(
                        "/rest/v1/wallet_transactions?select=id&user_id=eq." + userId +
                            "&type=eq.tournament_entry&status=eq.completed&reference_id=eq." +
                            myPlayerRow.optString("id") + "&limit=1",
                        token
                    )
                    roomPaymentVerified = paymentRows.length() > 0
                } catch (_: Exception) {
                    roomPaymentVerified = false
                }
            }
            if (complete(m)) {
                try {
                    val resultRows = Backend.loadRows("/rest/v1/player_match_results?select=user_id,kills,is_winner,prize_amount,results_submitted&tournament_id=eq." + id + "&results_submitted=eq.true", token)
                    results = (0 until resultRows.length()).map { resultRows.getJSONObject(it) }
                } catch (_: Exception) { results = emptyList() }
            }
            // Secure SECURITY DEFINER RPC checks auth.uid(), this player's
            // registration, their own completed entry debit, and admin release.
            // This avoids PostgREST nested-RLS filtering that can hide a valid row.
            if (registered) {
                try {
                    val roomRows = JSONArray(
                        Backend.rpc(
                            "get_my_tournament_room_details",
                            token,
                            JSONObject().put("p_tournament_id", id)
                        )
                    )
                    if (roomRows.length() > 0) {
                        room = roomRows.getJSONObject(0)
                        roomPaymentVerified = true
                    }
                } catch (e: Exception) {
                    room = null
                    roomLoadError = e.message ?: "Room details could not be loaded."
                }
            }
            if (totalSlots <= 0) detailMessage = "Admin ne tournament capacity set nahi ki."
            else if (registered) detailMessage = "You are already registered in this tournament."
            else if (occupiedSlots.size >= totalSlots) detailMessage = "SLOT FULL — registration closed."
        } catch (e: Exception) { detailMessage = e.message ?: "Tournament details load nahi hui." }
        finally { loading = false }
    }

    LaunchedEffect(openTournamentId, matches) {
        val targetId = openTournamentId
        if (!targetId.isNullOrBlank()) {
            val target = matches.firstOrNull { it.optString("id") == targetId }
            if (target != null) {
                selectedMatch = target
                loadDetails(target)
                onTournamentOpened()
            }
        }
    }

    // Load joined-player counts for all tournament cards in one request.
    LaunchedEffect(matches) {
        if (matches.isNotEmpty()) {
            try {
                val ids = matches.map { it.optString("id") }.filter { it.isNotBlank() }
                if (ids.isNotEmpty()) {
                    val filter = ids.joinToString(",")
                    val rows = Backend.loadRows(
                        "/rest/v1/players?select=tournament_id,user_id,status&tournament_id=in.($filter)&user_id=not.is.null",
                        token
                    )
                    val counts = mutableMapOf<String, Int>()
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONObject(i)
                        val status = row.optString("status").lowercase()
                        if (status !in listOf("cancelled", "rejected", "removed", "deleted")) {
                            val tournamentId = row.optString("tournament_id")
                            counts[tournamentId] = (counts[tournamentId] ?: 0) + 1
                        }
                    }
                    playerCounts = counts
                }
            } catch (_: Exception) {
                // Keep the last known card counts if a refresh temporarily fails.
            }
        }
    }

    // Refresh the opened tournament periodically so joined slots, player names,
    // and room credentials update without the player closing the dashboard.
    LaunchedEffect(selectedMatch?.optString("id").orEmpty()) {
        while (selectedMatch != null) {
            delay(10_000L)
            val match = selectedMatch ?: break
            loadDetails(match, preserveSelection = true)
        }
    }

    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 15.dp, vertical = 12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17130A)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("COMPETE & WIN", color = Gold, fontSize = 19.sp, fontWeight = FontWeight.Black)
                    Text("Choose a tournament and secure your slot", color = Muted, fontSize = 10.sp)
                }
                Text("⚔", color = Gold, fontSize = 28.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("TOURNAMENT SCHEDULE", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("↻ REFRESH", color = Gold) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("UPCOMING", "ONGOING", "COMPLETE").forEach { filter ->
                Button(
                    onClick = { statusFilter = filter },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (statusFilter == filter) Gold else Panel,
                        contentColor = if (statusFilter == filter) Color.Black else Muted
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) { Text(filter, fontSize = 9.sp, fontWeight = FontWeight.Black) }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        val modeMatches = matches.filter { match ->
            val mode = match.optString("sport").lowercase()
            when (modeFilter) {
                "BR" -> mode.startsWith("br_")
                "CS" -> mode.startsWith("cs_")
                "LONE_WOLF" -> mode == "lone_wolf"
                else -> true
            }
        }
        val visibleMatches = modeMatches.filter { match ->
            when (statusFilter) {
                "UPCOMING" -> upcoming(match)
                "ONGOING" -> ongoing(match)
                else -> complete(match)
            }
        }
        if (modeMatches.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No tournaments available for this game mode.", color = Muted) }
        else if (visibleMatches.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No " + statusFilter.lowercase() + " tournaments right now.", color = Muted) }
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(visibleMatches) { match ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable {
                    selectedMatch = match
                    scope.launch { loadDetails(match) }
                }) {
                    val presentation = tournamentPresentation(match.optString("sport"))
                    val matchTitle = presentation.match + " Match #" + tournamentMatchNumber(match.optString("id"))
                    Column {
                        Box(Modifier.fillMaxWidth().height(145.dp)) {
                            TournamentPoster(match.optString("sport"))
                            TournamentUploadedImage(match.optString("image_url"), Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                                Text(presentation.banner, color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                Text(matchTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
                            }
                        }
                        Column(Modifier.padding(15.dp)) {
                            Text(date(match.optString("starts_at")), color = Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Metric("PRIZE POOL", "₹" + match.optString("prize_pool", "0"))
                                Metric("PER KILL", "₹" + match.optString("per_kill", "0"))
                                Metric("ENTRY FEE", "₹" + match.optString("entry_fee", "0"))
                            }
                            if (match.optString("sport").startsWith("br_")) Text("🏆 BOOYAH REWARD: ₹" + match.optString("booyah_reward", "0"), color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 9.dp))
                            Row(Modifier.fillMaxWidth().padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) { Text("TYPE", color = Muted, fontSize = 9.sp); Text(presentation.type, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                Column(Modifier.weight(1f)) { Text("VERSION", color = Muted, fontSize = 9.sp); Text(presentation.version, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                Column(Modifier.weight(1f)) { Text("MAP", color = Muted, fontSize = 9.sp); Text(match.optString("map_name", "Not set").ifBlank { "Not set" }, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                            }
                            val cardMode = match.optString("sport").lowercase()
                            val cardCapacity = capacity(cardMode)
                            val cardTotalSlots = if (cardMode.startsWith("cs_") || cardMode == "lone_wolf") {
                                cardCapacity * 2
                            } else {
                                match.optInt("max_teams", 0) * cardCapacity
                            }
                            val cardJoined = playerCounts[match.optString("id")] ?: 0
                            val cardSlotsLeft = (cardTotalSlots - cardJoined).coerceAtLeast(0)
                            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(match.optString("status", "open").uppercase(), color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                Text("$cardSlotsLeft / $cardTotalSlots SLOTS LEFT", color = if (cardSlotsLeft > 0) Color(0xFF55D68B) else Color(0xFFFF7777), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(onClick = { selectedMatch = match; scope.launch { loadDetails(match) } }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                                Text("VIEW TOURNAMENT", fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }
    }

    val selected = selectedMatch
    if (selected != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { if (!joining) selectedMatch = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f).background(Black, RoundedCornerShape(20.dp)).border(1.dp, Color(0xFF5A4510), RoundedCornerShape(20.dp)).padding(15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("TOURNAMENT DASHBOARD", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        val presentation = tournamentPresentation(selected.optString("sport"))
                        Text(presentation.match + " Match #" + tournamentMatchNumber(selected.optString("id")), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    }
                    TextButton(onClick = { if (!joining) selectedMatch = null }) { Text("CLOSE ✕", color = Muted) }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(11.dp))) {
                                    TournamentPoster(selected.optString("sport"))
                                    TournamentUploadedImage(selected.optString("image_url"), Modifier.fillMaxSize())
                                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                                    Text(tournamentPresentation(selected.optString("sport")).banner, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
                                }
                                Text(tournamentPresentation(selected.optString("sport")).match.uppercase(), color = Gold, fontSize = 19.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 10.dp))
                                Text("📅 " + date(selected.optString("starts_at")), color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
                                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("PRIZE POOL" to "₹" + selected.optString("prize_pool", "0"), "PER KILL" to "₹" + selected.optString("per_kill", "0"), "ENTRY FEE" to "₹" + selected.optString("entry_fee", "0")).forEach { pair ->
                                        Column(Modifier.weight(1f).background(Color(0xFF211B0B), RoundedCornerShape(9.dp)).padding(8.dp)) {
                                            Text(pair.first, color = Muted, fontSize = 8.sp)
                                            Text(pair.second, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Black)
                                        }
                                    }
                                }
                                if (selected.optString("sport").startsWith("br_")) Text("🏆 BOOYAH REWARD: ₹" + selected.optString("booyah_reward", "0"), color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 9.dp))
                                Row(Modifier.fillMaxWidth().padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val presentation = tournamentPresentation(selected.optString("sport"))
                                    Column(Modifier.weight(1f)) { Text("TYPE", color = Muted, fontSize = 9.sp); Text(presentation.type, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                    Column(Modifier.weight(1f)) { Text("VERSION", color = Muted, fontSize = 9.sp); Text(presentation.version, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                    Column(Modifier.weight(1f)) { Text("MAP", color = Muted, fontSize = 9.sp); Text(selected.optString("map_name", "Not set").ifBlank { "Not set" }, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                }
                                Text("📌 STATUS: " + selected.optString("status", "open").uppercase(), color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                                val description = selected.optString("description")
                                if (description.isNotBlank() && description != "null") {
                                    Text("TOURNAMENT DESCRIPTION", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp))
                                    Text(description, color = Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 5.dp))
                                }
                            }
                        }
                    }
                    if (registered) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF5A4510), RoundedCornerShape(14.dp))
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text("🎮 TOURNAMENT ROOM DETAILS", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                    if (roomLoadError.isNotBlank()) {
                                        Text("Room details could not load: $roomLoadError", color = Color(0xFFFF7777), fontSize = 10.sp, lineHeight = 16.sp)
                                        TextButton(onClick = { scope.launch { loadDetails(selected, preserveSelection = true) } }) { Text("REFRESH ROOM DETAILS", color = Gold) }
                                    } else if (room == null && !roomPaymentVerified) {
                                        Text("Your entry payment is being verified. Room details will appear here after verification.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                                    } else if (room == null) {
                                        Text("Admin room ID aur password submit/release karega to yahin show honge.", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                                        TextButton(onClick = { scope.launch { loadDetails(selected, preserveSelection = true) } }) { Text("CHECK AGAIN", color = Gold) }
                                    } else {
                                        val tournamentRoomId = room!!.optString("room_id").takeIf { it.isNotBlank() && it != "null" }
                                            ?: room!!.optString("custom_id").takeIf { it.isNotBlank() && it != "null" } ?: "Not provided"
                                        val tournamentRoomPassword = room!!.optString("room_password").takeIf { it.isNotBlank() && it != "null" }
                                            ?: room!!.optString("custom_password").takeIf { it.isNotBlank() && it != "null" } ?: "Not provided"
                                        Text("TOURNAMENT ID", color = Muted, fontSize = 9.sp)
                                        Text(tournamentRoomId, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        Text("TOURNAMENT PASSWORD", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                                        Text(tournamentRoomPassword, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        Text("RELEASED: " + date(room!!.optString("room_released_at")), color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                                        TextButton(onClick = { scope.launch { loadDetails(selected, preserveSelection = true) } }) { Text("REFRESH", color = Gold) }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(13.dp)) {
                                Text("⚠ MATCH INSTRUCTIONS", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                listOf("Admin ke release karte hi Room ID & Password registered players ke dashboard mein show honge.", "Room details sirf registered players ko milengi.", "Join karte waqt apna exact Free Fire in-game name enter karein.", "Room ID aur Password kisi ke saath share na karein.", "Hacks, scripts, configs aur unfair gameplay prohibited hain.", "Match start hone se pehle room join karein.", "Late entry aur rule violations par disqualification ho sakti hai.").forEach {
                                    Text("• " + it, color = Muted, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
                                }
                                Text("PLAY FAIR • RESPECT ALL • GOOD LUCK!", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp))
                            }
                        }
                    }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(13.dp)) {
                                Text("SLOT AVAILABILITY", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Gold)
                                else {
                                    val available = (totalSlots - joinedCount).coerceAtLeast(0)
                                    Text("Total Slots: " + totalSlots + "  •  Joined Players: " + joinedCount, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
                                    Text(available.toString() + " SLOTS LEFT", color = if (available > 0) Color(0xFF55D68B) else Color(0xFFFF7777), fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 5.dp))
                                    if (registered) Text("✅ YOU HAVE JOINED THIS TOURNAMENT", color = Color(0xFF55D68B), fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
                                    else if (available == 0) Text("🔒 SLOT FULL — REGISTRATION CLOSED", color = Color(0xFFFF7777), fontSize = 11.sp, fontWeight = FontWeight.Black)
                                    else if (upcoming(selected)) {
                                        Text("FREE FIRE NAME", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 10.dp))
                                        OutlinedTextField(
                                            value = ffNameConfirmation,
                                            onValueChange = { ffNameConfirmation = it.take(40) },
                                            modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                                            label = { Text("Enter your Free Fire in-game name") },
                                            singleLine = true
                                        )
                                        Text("Sirf aapka Free Fire in-game name required hai. UID ya profile name match karna zaroori nahi.", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 5.dp))
                                        Text("Select any available slot. Occupied slots are disabled.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 7.dp))
                                        val mode = selected.optString("sport").lowercase()
                                        val cap = capacity(mode)
                                        val grouped = mode == "br_duo" || mode == "br_squad" || mode.startsWith("cs_") || mode == "lone_wolf"
                                        val groupCount = if (mode.startsWith("cs_") || mode == "lone_wolf") 2 else (totalSlots + cap - 1) / cap
                                        if (grouped) {
                                            repeat(groupCount) { group ->
                                                val heading = when {
                                                    mode.startsWith("cs_") || mode == "lone_wolf" -> if (group == 0) "TEAM A" else "TEAM B"
                                                    mode == "br_duo" -> "DUO " + (group + 1)
                                                    else -> "SQUAD " + (group + 1)
                                                }
                                                Text(heading, color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 10.dp))
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    repeat(cap) { local ->
                                                        val slot = group * cap + local + 1
                                                        if (slot <= totalSlots) {
                                                            val full = slot in effectiveOccupiedSlots
                                                            val chosen = selectedSlot == slot
                                                            OutlinedButton(onClick = { selectedSlot = slot }, enabled = !full, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 1.dp, vertical = 3.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = if (chosen) Gold else Color.Transparent, contentColor = if (chosen) Color.Black else Color.White, disabledContentColor = Color(0xFFFF7777))) {
                                                                Text(if (full) "FULL" else if (chosen) "✓ " + slot else slot.toString(), fontSize = 9.sp)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            repeat((totalSlots + 3) / 4) { rowIndex ->
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    repeat(4) { col ->
                                                        val slot = rowIndex * 4 + col + 1
                                                        if (slot <= totalSlots) {
                                                            val full = slot in effectiveOccupiedSlots
                                                            val chosen = selectedSlot == slot
                                                            OutlinedButton(onClick = { selectedSlot = slot }, enabled = !full, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 1.dp, vertical = 3.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = if (chosen) Gold else Color.Transparent, contentColor = if (chosen) Color.Black else Color.White, disabledContentColor = Color(0xFFFF7777))) {
                                                                Text(if (full) "FULL" else if (chosen) "✓ " + slot else slot.toString(), fontSize = 9.sp)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = rulesAccepted, onCheckedChange = { rulesAccepted = it }, colors = CheckboxDefaults.colors(checkedColor = Gold))
                                            Text("I agree to tournament rules", color = Muted, fontSize = 10.sp)
                                        }
                                    }
                                }
                                if (detailMessage.isNotBlank()) Text(detailMessage, color = Gold, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
                            }
                        }
                    }
                    if (complete(selected)) {
                        item {
                            Column {
                                Text("🏆 MATCH WINNINGS", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                val winners = results.filter { it.optDouble("prize_amount", 0.0) > 0 }.sortedByDescending { it.optDouble("prize_amount", 0.0) }
                                if (winners.isEmpty()) Text("Abhi koi winning amount submit nahi hua.", color = Muted, fontSize = 11.sp)
                                winners.forEachIndexed { index, result ->
                                    val playerName = joinedPlayers.firstOrNull { it.optString("user_id") == result.optString("user_id") }?.optString("name") ?: "Player"
                                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                        Row(Modifier.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("#" + (index + 1), color = Gold, fontWeight = FontWeight.Black)
                                            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                                                Text(playerName, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                Text("Kills: " + result.optInt("kills", 0), color = Muted, fontSize = 10.sp)
                                            }
                                            Text("₹" + result.optString("prize_amount", "0"), color = Gold, fontWeight = FontWeight.Black)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (upcoming(selected) && !registered && !loading && totalSlots > 0 && occupiedSlots.size < totalSlots) {
                    Button(
                        onClick = {
                            scope.launch {
                                joining = true
                                detailMessage = "Processing wallet payment…"
                                try {
                                    val enteredFreeFireName = ffNameConfirmation.trim()
                                    if (enteredFreeFireName.isBlank()) throw IOException("Apna Free Fire in-game name enter karein.")
                                    Backend.requestAsync(
                                        "/rest/v1/profiles?id=eq.$userId",
                                        token,
                                        "PATCH",
                                        JSONObject().put("ff_name", enteredFreeFireName),
                                        "return=minimal"
                                    )
                                    detailMessage = onJoin(selected.optString("id"), selectedSlot)
                                    onRefresh()
                                    loadDetails(selected)
                                } catch (e: Exception) { detailMessage = e.message ?: "Tournament join failed." }
                                finally { joining = false }
                            }
                        },
                        enabled = !joining && selectedSlot > 0 && selectedSlot !in effectiveOccupiedSlots &&
                            rulesAccepted && ffNameConfirmation.trim().isNotBlank(),
                        modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)
                    ) { Text(if (joining) "PROCESSING PAYMENT…" else "JOIN TOURNAMENT & PAY", fontWeight = FontWeight.Black) }
                }
            }
        }
    }
}

@Composable
private fun ZoxyV3CheckoutDialog(
    token: String,
    sdkUrl: String,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.94f)
                .padding(10.dp).clip(RoundedCornerShape(18.dp)).background(Color.White)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("ZOXY V3 SECURE PAYMENT", color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 13.sp)
                TextButton(onClick = onDismiss) { Text("CLOSE", color = Color(0xFF2864D8), fontWeight = FontWeight.Bold) }
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { viewContext ->
                    WebView(viewContext).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(true)
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                val target = url ?: return false
                                val uri = Uri.parse(target)
                                if (uri.scheme == "intent") {
                                    try { viewContext.startActivity(Intent.parseUri(target, Intent.URI_INTENT_SCHEME)) } catch (_: Exception) { }
                                    return true
                                }
                                if (uri.scheme in setOf("upi", "phonepe", "tez", "paytmmp", "gpay")) {
                                    try { viewContext.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Exception) { }
                                    return true
                                }
                                return false
                            }
                        }
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun paymentSuccess() {
                                (viewContext as? Activity)?.runOnUiThread { onSuccess() }
                            }
                            @JavascriptInterface
                            fun paymentClosed() {
                                (viewContext as? Activity)?.runOnUiThread { onDismiss() }
                            }
                        }, "ESPORTIX")
                        val jsToken = JSONObject.quote(token)
                        val jsSdkUrl = JSONObject.quote(sdkUrl)
                        val html = """
                            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1"></head>
                            <body style="margin:0;background:#fff;font-family:Arial,sans-serif">
                            <div id="status" style="padding:18px;text-align:center;color:#555">Opening secure payment…</div>
                            <script src=$jsSdkUrl></script>
                            <script>
                              (function(){
                                try {
                                  if (typeof PGCheckout !== 'function') throw new Error('Zoxy V3 SDK could not load.');
                                  var checkout = new PGCheckout({
                                    token: $jsToken,
                                    autoRedirect: false,
                                    onSuccess: function(){ document.getElementById('status').innerText='Payment received. Verifying with ESPORTIX…'; ESPORTIX.paymentSuccess(); },
                                    onFailure: function(){ document.getElementById('status').innerText='Payment failed. You can close this window and retry.'; },
                                    onClose: function(){ ESPORTIX.paymentClosed(); }
                                  });
                                  checkout.open();
                                } catch(e) {
                                  document.getElementById('status').innerText = e && e.message ? e.message : 'Unable to open Zoxy payment.';
                                }
                              })();
                            </script></body></html>
                        """.trimIndent()
                        loadDataWithBaseURL("https://www.zoxy.in/", html, "text/html", "UTF-8", null)
                    }
                }
            )
            Text(
                "Wallet credit tabhi hoga jab server payment ko verify karega.",
                color = Color(0xFF666666), fontSize = 10.sp,
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.WalletScreen(token: String, userId: String, balance: String, initialTab: String = "DEPOSIT", onRefresh: () -> Unit, onStatus: (String) -> Unit, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf("") }
    var utr by remember { mutableStateOf("") }
    var paymentUpiId by remember { mutableStateOf("elightffarena@ptaxis") }
    var paymentQrImageData by remember { mutableStateOf<String?>(null) }
    var upi by remember { mutableStateOf("") }
    var withdrawMethod by remember { mutableStateOf("Paytm") }
    var redeemEmail by remember { mutableStateOf("") }
    var redeemRequests by remember { mutableStateOf(listOf<JSONObject>()) }
    var zoxyOrder by remember { mutableStateOf<JSONObject?>(null) }
    var zoxyPaymentStatus by remember { mutableStateOf("pending") }
    val upiPendingPrefs = remember(userId) { context.getSharedPreferences("esportix_upi_pending", Context.MODE_PRIVATE) }
    var upiGatewayOrderId by remember(userId) { mutableStateOf(upiPendingPrefs.getString("pending_order_$userId", "").orEmpty()) }
    var upiGatewayOrderAmount by remember(userId) { mutableStateOf(upiPendingPrefs.getString("pending_amount_$userId", "0").orEmpty().toDoubleOrNull() ?: 0.0) }
    var manualPayment by remember { mutableStateOf(false) }
    var upiGatewayPayment by remember { mutableStateOf(false) }
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    var selectedPreset by remember { mutableIntStateOf(-1) }
    var depositStep by remember { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    BackHandler(enabled = tab != "OVERVIEW") { tab = if (tab == "REDEEM") "WITHDRAW" else "OVERVIEW"; depositStep = 1; note = "" }
    LaunchedEffect(tab, token, userId) {
        if (tab == "REDEEM") {
            while (true) {
                try {
                    val rows = Backend.loadRows("/rest/v1/redeem_code_requests?select=id,amount,redeem_email,status,redeem_code,admin_note,created_at,processed_at&user_id=eq.$userId&order=created_at.desc&limit=100", token)
                    redeemRequests = (0 until rows.length()).map { rows.getJSONObject(it) }
                } catch (_: Exception) { }
                delay(15000L)
            }
        }
    }
    var deposits by remember { mutableStateOf(listOf<JSONObject>()) }
    var withdrawals by remember { mutableStateOf(listOf<JSONObject>()) }
    var proofUri by remember { mutableStateOf<Uri?>(null) }
    var proofFor by remember { mutableStateOf("") }
    var ledger by remember { mutableStateOf(listOf<JSONObject>()) }
    var statementFor by remember { mutableStateOf("") }
    val screenshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        proofUri = uri
        if (uri != null && proofFor.isNotBlank()) {
            scope.launch {
                busy = true
                try {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Screenshot could not be read.")
                    if (bytes.size > 8*1024*1024) throw IOException("Screenshot maximum size is 8 MB.")
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val ext = if (mime.contains("png")) "png" else if (mime.contains("webp")) "webp" else "jpg"
                    val path = "$userId/$proofFor/${System.currentTimeMillis()}.$ext"
                    Backend.uploadObject("deposit-proofs", path, bytes, mime, token)
                    Backend.rpc("update_pending_deposit_proof", token, JSONObject().put("p_deposit_id", proofFor).put("p_payment_proof_path", path))
                    note = "Payment screenshot uploaded."
                    loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                } catch (e: Exception) { note = e.message ?: "Screenshot upload failed." }
                finally { busy = false; proofFor = "" }
            }
        }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && statementFor.isNotBlank()) {
            scope.launch {
                busy = true
                try {
                    val row = Backend.loadRows("/rest/v1/withdrawals?select=id,status,created_at,user_bank_statement_path&id=eq.$statementFor&user_id=eq.$userId&limit=1", token)
                    if (row.length() == 0) throw IOException("Withdrawal record not found.")
                    val item = row.getJSONObject(0)
                    val age = System.currentTimeMillis() - java.time.Instant.parse(item.optString("created_at")).toEpochMilli()
                    if (item.optString("status") != "approved" || age < 3L*24*60*60*1000 || !item.isNull("user_bank_statement_path")) throw IOException("PDF upload is allowed once, after 3 days on approved withdrawal.")
                    val mime = context.contentResolver.getType(uri)
                    if (mime != "application/pdf") throw IOException("Please select a valid PDF bank statement.")
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Could not read selected PDF.")
                    if (bytes.size > 5*1024*1024) throw IOException("PDF maximum size is 5 MB.")
                    if (bytes.size < 5 || !String(bytes.copyOfRange(0, 5), Charsets.US_ASCII).startsWith("%PDF-")) throw IOException("Selected file is not a valid PDF.")
                    val path = "$userId/$statementFor/${System.currentTimeMillis()}.pdf"
                    Backend.uploadObject("withdrawal-bank-statements", path, bytes, "application/pdf", token)
                    Backend.rpc("submit_withdrawal_bank_statement", token, JSONObject().put("p_withdrawal_id", statementFor).put("p_file_path", path))
                    note = "Bank statement PDF successfully submitted."
                    loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                } catch (e: Exception) { note = e.message ?: "PDF upload failed." }
                finally { busy = false; statementFor = "" }
            }
        }
    }

    suspend fun reloadLedger() {
        try {
            val data = Backend.loadRows("/rest/v1/wallet_transactions?select=id,amount,type,status,description,created_at&user_id=eq.$userId&order=created_at.desc&limit=100", token)
            ledger = (0 until data.length()).map { data.getJSONObject(it) }
        } catch (_: Exception) { ledger = emptyList() }
    }
    LaunchedEffect(token, userId) {
        while (true) {
            loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
            reloadLedger()
            delay(10_000L)
        }
    }

    val numeric = amount.toDoubleOrNull() ?: 0.0
    LaunchedEffect(upiGatewayOrderId, token, userId) {
        val orderId = upiGatewayOrderId
        if (orderId.isNotBlank()) {
            var checks = 0
            var terminal = false
            while (checks < 360 && !terminal) {
                checks++
                try {
                    val verified = Backend.checkUpiGatewayOrder(token, orderId)
                    when (verified.optString("payment_status", "pending").lowercase()) {
                        "paid" -> {
                            val result = verified.optJSONObject("result")
                            val credited = result?.optDouble("credited_amount", upiGatewayOrderAmount)
                                ?.takeIf { it > 0.0 } ?: upiGatewayOrderAmount
                            depositStep = 5
                            note = "Deposit successful! ₹" + String.format(java.util.Locale.US, "%.2f", credited) + " wallet mein add ho gaye."
                            loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                            reloadLedger()
                            onRefresh()
                            val alreadyNotified = upiPendingPrefs.getBoolean("notified_$orderId", false)
                            if (!alreadyNotified) {
                                showUpiDepositSuccessNotification(context, credited, orderId)
                                upiPendingPrefs.edit().putBoolean("notified_$orderId", true).apply()
                            }
                            upiPendingPrefs.edit()
                                .remove("pending_order_$userId")
                                .remove("pending_amount_$userId")
                                .apply()
                            upiGatewayOrderId = ""
                            terminal = true
                        }
                        "failed", "cancelled", "canceled", "expired" -> {
                            val state = verified.optString("payment_status").uppercase()
                            note = "UPI payment $state. Wallet mein amount add nahi hua."
                            upiPendingPrefs.edit().remove("pending_order_$userId").remove("pending_amount_$userId").apply()
                            upiGatewayOrderId = ""
                            terminal = true
                        }
                    }
                } catch (_: Exception) { }
                if (!terminal && checks < 360) delay(5000L)
            }
            if (!terminal) note = "Payment abhi verify nahi hui. Wallet credit sirf gateway confirmation ke baad hoga. Thodi der baad dobara check karein."
        }
    }
    // Verify payment server-side every 5 seconds; stop on terminal state or after 30 minutes.
    LaunchedEffect(zoxyOrder?.optString("order_id"), depositStep, manualPayment) {
        val orderId = zoxyOrder?.optString("order_id").orEmpty()
        if (depositStep == 3 && !manualPayment && orderId.isNotBlank()) {
            var checks = 0
            var terminal = false
            while (checks < 360 && !terminal) {
                checks++
                try {
                    val status = Backend.zoxyOrderStatus(token, orderId)
                    zoxyPaymentStatus = status.optString("payment_status", "pending").lowercase()
                    when (zoxyPaymentStatus) {
                        "paid" -> {
                            depositStep = 5
                            loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                            reloadLedger()
                            onRefresh()
                            terminal = true
                        }
                        "failed", "expired", "cancelled", "error" -> {
                            note = "Zoxy payment ${zoxyPaymentStatus}. Naya deposit order create karein."
                            terminal = true
                        }
                    }
                } catch (_: Exception) { }
                if (!terminal && checks < 360) delay(5000L)
            }
            if (!terminal) {
                zoxyPaymentStatus = "expired"
                note = "Zoxy payment order 30 minutes ke baad expire ho gaya. Naya order create karein."
            }
        }
    }
    // Pull admin-managed deposit QR and UPI ID while the wallet screen is open.
    LaunchedEffect(token, userId) {
        while (true) {
            try {
                val settings = Backend.loadRows("/rest/v1/payment_settings?select=upi_id,qr_image_data&id=eq.true&limit=1", token)
                if (settings.length() > 0) {
                    val row = settings.getJSONObject(0)
                    paymentUpiId = "elightffarena@ptaxis"
                    // Build a clean, amount-specific UPI QR from the confirmed receiver ID.
                    // The uploaded decorative QR image is not used because it did not decode as a valid QR.
                    paymentQrImageData = null
                }
            } catch (_: Exception) { }
            delay(10_000L)
        }
    }


    val todayIst = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"))
    val withdrawalsUsedToday = withdrawals.count { row ->
        runCatching {
            java.time.Instant.parse(row.optString("created_at"))
                .atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate() == todayIst
        }.getOrDefault(false)
    }
    val withdrawalsRemainingToday = (3 - withdrawalsUsedToday).coerceAtLeast(0)
    // Deposits have no platform fee. Withdrawal fee is handled separately.
    val fee = 0.0
    val total = numeric

    val depositedTotal = deposits.filter { it.optString("status").equals("approved", true) }.sumOf { it.optDouble("amount", 0.0) }
    val winningTotal = ledger.filter { it.optString("type").contains("winning", true) || it.optString("type").contains("prize", true) }.sumOf { it.optDouble("amount", 0.0) }
    val earningCount = ledger.count { it.optString("type").contains("earning", true) || it.optString("type").contains("referral", true) }
    val payoutCount = withdrawals.count { it.optString("status").equals("approved", true) }
    val payoutTotal = withdrawals.filter { it.optString("status").equals("approved", true) }.sumOf { it.optDouble("payout_amount", 0.0) }
    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (tab == "DEPOSIT" || tab == "TRANSACTIONS") {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { tab = "OVERVIEW"; depositStep = 1; note = "" }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) { Text("‹", color = Color(0xFF20243A), fontSize = 28.sp) }
                Text(if (tab == "DEPOSIT") "Add Coins" else "Transactions", color = Color(0xFF20243A), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Text(if (tab == "OVERVIEW") "MY WALLET" else "WITHDRAW", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            if (tab == "WITHDRAW") Text("Request payout and view your withdrawal history", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
        }
        if (tab == "WITHDRAW") {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text("AVAILABLE BALANCE", color = Muted, fontSize = 11.sp)
                    Text(balance, color = Color(0xFF171717), fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
                    Text("Live balance from your ESPORTIX wallet", color = Muted, fontSize = 10.sp)
                }
            }
        }
        if (tab == "OVERVIEW") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3EBFF)), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) { Text("TOTAL BALANCE", color = Color(0xFF59657D), fontSize = 12.sp); Text(balance, color = Color(0xFF11172B), fontSize = 32.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp)) }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("👛", fontSize = 46.sp)
                                Button(onClick = { tab = "TRANSACTIONS" }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF303030)), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text("Transactions ›", color = Color.White, fontSize = 11.sp) }
                            }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("WITHDRAWAL / PAYOUT", color = Color(0xFF888888), fontSize = 12.sp); Text("₹" + "%.1f".format(payoutTotal), color = Color(0xFF151515), fontSize = 19.sp, fontWeight = FontWeight.Bold); Text("$payoutCount completed payouts", color = Color(0xFF777777), fontSize = 10.sp) }
                                Button(onClick = { tab = "WITHDRAW"; amount = ""; note = "" }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF0F0F0), contentColor = Color(0xFF333333)), shape = RoundedCornerShape(28.dp)) { Text("⌃ Withdraw", fontWeight = FontWeight.Bold) }
                            }
                            Divider(color = Color(0xFFEAEAEA))
                            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("TOTAL DEPOSITED", color = Color(0xFF888888), fontSize = 12.sp); Text("₹" + "%.1f".format(depositedTotal), color = Color(0xFF151515), fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                                Button(onClick = { tab = "DEPOSIT"; amount = ""; depositStep = 1; note = ""; manualPayment = false }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A889)), shape = RoundedCornerShape(28.dp)) { Text("+ Deposit", color = Color.White, fontWeight = FontWeight.Bold) }
                            }
                            Divider(color = Color(0xFFEAEAEA))
                            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) { Column { Text("Winning", color = Color(0xFF888888), fontSize = 13.sp); Text("₹" + "%.1f".format(winningTotal), color = Color(0xFF151515), fontSize = 19.sp, fontWeight = FontWeight.Bold) } }
                            Divider(color = Color(0xFFEAEAEA))
                            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) { Column { Text("Earnings", color = Color(0xFF888888), fontSize = 13.sp); Text(earningCount.toString(), color = Color(0xFF151515), fontSize = 19.sp, fontWeight = FontWeight.Bold) } }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) { Text("🛡️", fontSize = 28.sp, modifier = Modifier.padding(end = 12.dp)); Column { Text("Only winnings can be redeemed.", color = Color(0xFF666666), fontSize = 12.sp); Text("Fast withdrawals, processed within 12 hours!", color = Color(0xFF222222), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) } }
                    }
                }
            }
        } else if (tab == "DEPOSIT") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = if (depositStep == 3 && manualPayment) Color(0xFF101629) else Color.White), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().border(if (depositStep == 3 && manualPayment) 2.dp else 1.dp, if (depositStep == 3 && manualPayment) androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color(0xFF00E5FF), Color(0xFF7C4DFF), Color(0xFFFF2D95), Color(0xFFFFC107), Color(0xFF00FF9D), Color(0xFF00E5FF))) else androidx.compose.ui.graphics.SolidColor(Color(0xFFE0E2E8)), RoundedCornerShape(18.dp))) {
                        Column(Modifier.padding(16.dp)) {
                            if (depositStep == 1) {
                                Text("SELECT PAYMENT METHOD", color = Color(0xFF171A2B), fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 14.dp))
                                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Card(Modifier.weight(1f).clickable { manualPayment = true; upiGatewayPayment = false }.border(1.dp, if (manualPayment) Color(0xFF3868D9) else Color(0xFFBBBBBB), RoundedCornerShape(12.dp)), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp)) { Text("▦", fontSize = 23.sp); Text("Manual UPI", color = Color(0xFF20243A), fontWeight = FontWeight.Bold, fontSize = 13.sp); Text("QR / UPI ID + UTR", color = Color(0xFF888888), fontSize = 10.sp) }
                                    }
                                }
                                Card(Modifier.fillMaxWidth().padding(top = 10.dp).clickable { manualPayment = false; upiGatewayPayment = false }.border(1.dp, if (!manualPayment && !upiGatewayPayment) Color(0xFF3868D9) else Color(0xFFBBBBBB), RoundedCornerShape(12.dp)), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) { Text("Zoxy Payments", color = Color(0xFF20243A), fontWeight = FontWeight.Bold, fontSize = 13.sp); Text("Hosted secure UPI checkout", color = Color(0xFF888888), fontSize = 10.sp) }
                                        Text(if (!manualPayment && !upiGatewayPayment) "✓ SELECTED" else "SELECT", color = Color(0xFF3868D9), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFECEFFF)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("SELECT THE AMOUNT", color = Color(0xFF20243A), fontWeight = FontWeight.Bold, fontSize = 14.sp); Text("Choose any amount to add coins", color = Color(0xFF777F96), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) }; Text("🪙👛", fontSize = 29.sp) }
                                }
                                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(10, 20, 50, 100, 200).forEachIndexed { index, value ->
                                        OutlinedButton(onClick = { selectedPreset = index; amount = value.toString() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp, vertical = 9.dp), shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, if (selectedPreset == index) Color(0xFF3868D9) else Color(0xFFCCCCCC)), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF24283A))) { Text("₹$value", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                                OutlinedTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' }; selectedPreset = -1 }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("Amount") }, leadingIcon = { Text("₹", color = Color(0xFF6B63D9), fontSize = 20.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color(0xFF20243A), unfocusedTextColor = Color(0xFF20243A), focusedBorderColor = Color(0xFF3868D9), unfocusedBorderColor = Color(0xFFDDDDDD), focusedLabelColor = Color(0xFF777777), unfocusedLabelColor = Color(0xFF888888)))
                                Button(onClick = {
                                    if (numeric < 10) note = "Minimum deposit ₹10 hai."
                                    else if (numeric > 5000) note = "Maximum deposit ₹5,000 hai."
                                    else if (manualPayment) { note = ""; depositStep = 3 }
                                    else if (upiGatewayPayment) {
                                        scope.launch {
                                            busy = true; note = "Creating secure UPI Gateway order..."
                                            try {
                                                val created = Backend.createUpiGatewayOrder(token, numeric)
                                                val data = created.optJSONObject("data") ?: throw IOException(created.optString("error", "UPI Gateway order create nahi hua."))
                                                val paymentUrl = data.optString("payment_url")
                                                val paymentUri = Uri.parse(paymentUrl)
                                                val payableAmount = data.optDouble("amount", numeric)
                                                if (!created.optBoolean("success") || data.optString("order_id").isBlank() || payableAmount < numeric || payableAmount - numeric > 0.01001 || paymentUri.scheme != "https" || paymentUri.host !in setOf("upigateways.in", "www.upigateways.in") || !paymentUri.path.orEmpty().startsWith("/pay/")) throw IOException("UPI Gateway checkout details invalid.")
                                                upiGatewayOrderId = data.optString("order_id")
                                                upiGatewayOrderAmount = payableAmount
                                                upiPendingPrefs.edit()
                                                    .putString("pending_order_$userId", upiGatewayOrderId)
                                                    .putString("pending_amount_$userId", payableAmount.toString())
                                                    .apply()
                                                context.startActivity(Intent(Intent.ACTION_VIEW, paymentUri))
                                                note = "UPI payment page opened. Done dabakar app mein wapas aayein; payment server se verify hote hi wallet update hoga."
                                            } catch (e: Exception) { note = e.message ?: "UPI Gateway order create nahi ho saka." }
                                            finally { busy = false }
                                        }
                                    } else {
                                        scope.launch {
                                            busy = true; note = "Creating secure Zoxy payment..."
                                            try {
                                                val created = Backend.createZoxyOrder(token, numeric)
                                                if (!created.optBoolean("success") || created.optString("order_id").isBlank()) throw IOException(created.optString("error", "Payment order create nahi hua."))
                                                val paymentUrl = created.optString("payment_url")
                                                val paymentUri = Uri.parse(paymentUrl)
                                                if (paymentUrl.isBlank() || paymentUri.scheme != "https" || paymentUri.host !in setOf("zoxy.in", "www.zoxy.in")) throw IOException("Zoxy V1 hosted checkout URL invalid.")
                                                zoxyOrder = created; zoxyPaymentStatus = "pending"; utr = ""; depositStep = 3; note = ""
                                                val chromeIntent = Intent(Intent.ACTION_VIEW, paymentUri).apply { setPackage("com.android.chrome") }
                                                try {
                                                    context.startActivity(chromeIntent)
                                                } catch (_: android.content.ActivityNotFoundException) {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, paymentUri))
                                                }
                                            } catch (e: Exception) { note = e.message ?: "Secure payment create nahi ho saka." }
                                            finally { busy = false }
                                        }
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2864D8), contentColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                                    Text(if (busy) "PLEASE WAIT..." else "🛡  PAY NOW  ›", fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                                }
                                Text("🛡  100% Secure Payment", color = Color(0xFF888888), fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF129B79)), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { Text("🛡  100% SECURE", color = Color.White, fontWeight = FontWeight.Black); Text("Safe · Fast · Reliable", color = Color.White, fontSize = 11.sp) }
                                }
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp)) { Text("How To Add Coins with Us?", color = Color(0xFF20243A), fontWeight = FontWeight.Bold, fontSize = 14.sp); listOf("Do not press back during payment.", "No hidden charges.", "Wait till the payment gets confirmed.", "Instant confirmation on successful payment.", "Payment is 100% secure.", "Contact support for transaction issues.").forEach { Text("•  " + it, color = Color(0xFF666666), fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp)) } }
                                }
                            } else if (depositStep == 3 && manualPayment) {
                                Text("MANUAL PAYMENT", color = Color(0xFF171717), fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
                                UpiQrCode(total, paymentUpiId, paymentQrImageData)
                                Text("UPI ID", color = Color(0xFF666666), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                                Text(paymentUpiId, color = Color(0xFF171717), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                OutlinedTextField(utr, { utr = it }, Modifier.fillMaxWidth().padding(top = 14.dp), label = { Text("Enter UTR") }, singleLine = true)
                                Button(onClick = {
                                    scope.launch {
                                        if (numeric < 10 || numeric > 5000) { note = "Deposit amount ₹10 se ₹5,000 ke beech hona chahiye."; return@launch }
                                        if (utr.trim().isBlank()) { note = "UTR compulsory hai."; return@launch }
                                        busy = true
                                        try {
                                            val body = JSONObject().put("user_id",userId).put("amount",numeric)
                                                .put("fee_amount",0).put("paid_amount",numeric)
                                                .put("transaction_id",utr.trim()).put("utr",utr.trim()).put("status","pending")
                                            val response = Backend.requestAsync("/rest/v1/deposits?select=id",token,"POST",body,"return=representation")
                                            if (JSONArray(response).length() == 0) throw IOException("Deposit request was not created.")
                                            note = "Deposit request submitted. Admin UTR verification ke baad wallet credit hoga."
                                            utr = ""; amount = ""; depositStep = 1
                                            loadWalletHistory(token,userId,{ deposits=it },{ withdrawals=it })
                                            reloadLedger()
                                        } catch(e:Exception) { note = e.message ?: "Deposit request failed." }
                                        finally { busy = false; onRefresh() }
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                                    Text(if (busy) "PLEASE WAIT..." else "SUBMIT", fontWeight = FontWeight.Black)
                                }
                            } else if (depositStep == 3 && !manualPayment && zoxyOrder != null) {
                                Text("ZOXY SECURE PAYMENT", color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                                Text("Your Zoxy V1 payment page has been opened in Chrome. Complete the payment there, then return to ESPORTIX. Wallet balance will update automatically after server confirmation.", color = Color(0xFF666666), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
                                Text("Order ID: " + zoxyOrder?.optString("order_id").orEmpty(), color = Color(0xFF171717), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Payment status: " + zoxyPaymentStatus.uppercase(), color = Color(0xFF2864D8), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                                Button(onClick = {
                                    try {
                                        val uri = Uri.parse(zoxyOrder?.optString("payment_url").orEmpty())
                                        if (uri.scheme != "https" || uri.host !in setOf("zoxy.in", "www.zoxy.in")) throw IOException("Zoxy V1 payment link invalid.")
                                        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply { setPackage("com.android.chrome") }
                                        try { context.startActivity(chromeIntent) } catch (_: android.content.ActivityNotFoundException) { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                    } catch (e: Exception) { note = e.message ?: "Chrome mein Zoxy payment page open nahi hua." }
                                }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2864D8), contentColor = Color.White)) {
                                    Text("CONTINUE TO PAY IN CHROME", fontWeight = FontWeight.Black)
                                }
                                Text("Payment verification runs automatically while you are in the app.", color = Color(0xFF666666), fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
                                OutlinedButton(onClick = { depositStep = 1; zoxyOrder = null; zoxyPaymentStatus = "pending"; note = "" }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("CANCEL / CHANGE AMOUNT") }
                            } else if (depositStep == 4) {
                                Text("PAYMENT COMPLETED?", color = Color(0xFF58D68D), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                                Text("UPI payment ke baad UTR enter karo.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                                Text("Wallet credit ₹${"%.2f".format(numeric)}  ·  Total paid ₹${"%.2f".format(total)}", color = Gold, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                                Text(
                                    "UTR is compulsory for faster deposit verification. Without your UTR, we may not be able to match your payment, and your deposit may not be credited.",
                                    color = Color(0xFFFFD76A),
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                )
                                OutlinedTextField(utr, { utr = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("UTR") }, singleLine = true)
                                OutlinedButton(onClick = { screenshotPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(if (proofUri == null) "ADD PAYMENT SCREENSHOT (OPTIONAL)" else "SCREENSHOT SELECTED", color = Gold) }
                                Button(onClick = {
                                    scope.launch {
                                        if (numeric < 10) { note = "Minimum deposit ₹10 hai."; return@launch }
                                        if (numeric > 5000) { note = "Maximum deposit ₹5,000 hai."; return@launch }
                                        if (utr.trim().isBlank()) { note = "UTR compulsory hai. Payment ka UTR enter karein."; return@launch }
                                        busy = true; note = "Submitting deposit request..."
                                        try {
                                            val body = JSONObject().put("user_id", userId).put("amount", numeric)
                                                .put("fee_amount", 0).put("paid_amount", numeric)
                                                .put("transaction_id", utr.trim()).put("utr", utr.trim()).put("status", "pending")
                                            val response = Backend.requestAsync("/rest/v1/deposits?select=id", token, "POST", body, "return=representation")
                                            val rows = JSONArray(response)
                                            if (rows.length() == 0) throw IOException("Deposit request was not created.")
                                            val depositId = rows.getJSONObject(0).optString("id")
                                            if (proofUri != null) {
                                                try {
                                                    val bytes = context.contentResolver.openInputStream(proofUri!!)?.use { it.readBytes() } ?: throw IOException("Screenshot could not be read.")
                                                    if (bytes.size > 8*1024*1024) throw IOException("Screenshot maximum size is 8 MB.")
                                                    val mime = context.contentResolver.getType(proofUri!!) ?: "image/jpeg"
                                                    val ext = if (mime.contains("png")) "png" else if (mime.contains("webp")) "webp" else "jpg"
                                                    val path = "$userId/$depositId/${System.currentTimeMillis()}.$ext"
                                                    Backend.uploadObject("deposit-proofs", path, bytes, mime, token)
                                                    Backend.rpc("update_pending_deposit_proof", token, JSONObject().put("p_deposit_id", depositId).put("p_payment_proof_path", path))
                                                } catch (proofError: Exception) { note = "Deposit request submitted; screenshot upload failed: ${proofError.message}" }
                                            }
                                            if (note.startsWith("Submitting")) note = "Deposit request submitted. Admin UTR verification ke baad wallet credit hoga."
                                            utr = ""; amount = ""; proofUri = null; depositStep = 1
                                            loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                                            reloadLedger()
                                        } catch (e: Exception) {
                                            val errorText = e.message.orEmpty()
                                            note = if (errorText.contains("23505", ignoreCase = true) ||
                                                errorText.contains("duplicate key", ignoreCase = true) ||
                                                errorText.contains("deposits_unique_utr", ignoreCase = true) ||
                                                errorText.contains("unique constraint", ignoreCase = true)) {
                                                "Ye UTR pehle ek deposit mein use ho chuka hai. Har payment ke liye apna original, naya UTR enter karein. Wallet dobara credit nahi hoga."
                                            } else {
                                                e.message ?: "Deposit request failed."
                                            }
                                        }
                                        finally { busy = false; onRefresh() }
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text(if (busy) "PLEASE WAIT..." else "SUBMIT DEPOSIT REQUEST", fontWeight = FontWeight.Black) }
                                OutlinedButton(onClick = { depositStep = 3 }, modifier = Modifier.fillMaxWidth()) { Text("BACK TO PAYMENT", color = Gold) }
                            }
                        }
                    }
                }
                if (depositStep == 5) item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10251C)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF58D68D), RoundedCornerShape(16.dp))) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("PAYMENT VERIFIED", color = Color(0xFF58D68D), fontWeight = FontWeight.Black, fontSize = 17.sp)
                            Text("Your ESPORTIX wallet has been updated.", color = Color.White, fontSize = 12.sp)
                            Button(onClick = { onRefresh(); depositStep = 1; amount = ""; utr = ""; zoxyOrder = null; manualPayment = false }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text("DONE", fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }
        } else if (tab == "TRANSACTIONS") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("DEPOSIT HISTORY", color = Gold, fontWeight = FontWeight.Bold) }
                if (deposits.isEmpty()) item { Text("No deposit history yet.", color = Muted) }
                items(deposits) { row ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("+ ₹${row.optString("amount", "0")}", color = Gold, fontWeight = FontWeight.Bold)
                                Text(row.optString("status", "pending").uppercase(), color = if (row.optString("status") == "approved") Color(0xFF58D68D) else Gold)
                            }
                            Text("Paid ₹${row.optString("paid_amount", row.optString("amount", "0"))} · Deposit fee ₹0", color = Muted, fontSize = 11.sp)
                            Text("UTR: ${row.optString("utr", row.optString("transaction_id", "—"))}", color = Muted, fontSize = 11.sp)
                            Text(row.optString("rejection_reason", ""), color = Color(0xFFFF7777), fontSize = 11.sp)
                            if (!row.isNull("payment_proof_path")) {
                                Button(onClick = { scope.launch { try { val url = Backend.signedUrl("deposit-proofs", row.optString("payment_proof_path"), token); context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { note = e.message ?: "Could not open proof." } } }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF174B39))) { Text("VIEW PAYMENT PROOF") }
                            } else if (row.optString("status") == "pending") {
                                OutlinedButton(onClick = { proofFor = row.optString("id"); screenshotPicker.launch("image/*") }) { Text("UPLOAD PAYMENT SCREENSHOT", color = Gold) }
                            }
                        }
                    }
                }
            }
        } else if (tab == "WITHDRAW") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE7F8F2)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Withdraw Your Winnings", color = Color(0xFF08765B), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text("Only win amount can be withdrawn", color = Color(0xFF64736F), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Withdraw to UPI", color = Color(0xFF171717), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text("$withdrawalsRemainingToday/3 withdrawals remaining today · 4% fee · Minimum ₹30", color = Color(0xFF666666), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                            listOf("Win Money To Deposit Money + Get 10% Extra Coin ✓", "Paytm", "PhonePe", "G-pay", "Fampay", "Other UPI").forEach { method ->
                                Row(Modifier.fillMaxWidth().clickable { withdrawMethod = method }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = withdrawMethod == method, onClick = { withdrawMethod = method })
                                    Text(method, color = Color(0xFF333333), fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                            Text("Enter UPI ID / Mobile / Email", color = Color(0xFF45445B), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                            OutlinedTextField(upi, { upi = it }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text("UPI ID") }, singleLine = true)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Select Amount", color = Color(0xFF171717), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                listOf("30","50","100","250").forEach { value ->
                                    OutlinedButton(onClick = { amount = value }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("₹ $value", color = Color(0xFF333333), fontSize = 12.sp) }
                                }
                            }
                            OutlinedTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' } }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("Coins to Withdraw") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                            Text("4% fee: ₹${"%.2f".format(numeric*0.04)} · You receive: ₹${"%.2f".format(numeric-numeric*0.04)}", color = Color(0xFF666666), fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
                        }
                    }
                }
                item {
                    Button(onClick = {
                        scope.launch {
                            if (withdrawalsRemainingToday <= 0) { note = "Aaj ki 3/3 withdrawal limit complete ho gayi. 12:00 AM IST ke baad try karein."; return@launch }
                            if (numeric < 30 || upi.trim().isBlank()) { note = "Minimum withdrawal ₹30 aur UPI ID required hai."; return@launch }
                            busy = true
                            try {
                                val destination = "$withdrawMethod: ${upi.trim()}"
                                val result = JSONObject(Backend.rpc("create_withdrawal_request", token, JSONObject().put("p_amount", numeric).put("p_upi_id", destination)))
                                note = "Withdrawal request submitted. Amount wallet se reserve hua. Payout: ₹${result.optString("payout_amount", "—")}."
                                amount = ""; upi = ""
                                onRefresh()
                                loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                                reloadLedger()
                            } catch (e: Exception) { note = e.message ?: "Withdrawal request failed." }
                            finally { busy = false }
                        }
                    }, enabled = !busy && withdrawalsRemainingToday > 0, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF079B78)), shape = RoundedCornerShape(15.dp)) {
                        Text(if (busy) "PLEASE WAIT..." else "🛡 WITHDRAW NOW", color = Color.White, fontWeight = FontWeight.Black)
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF08765B)), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("🛡 100% SECURE     │     ✓ Instant Transfer", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Why Withdraw With Us?", color = Color(0xFF171717), fontWeight = FontWeight.Bold)
                            Text("⭐ Instant Fast Transfer       🛡 Secure 100% Safe       ▣ Multiple Methods", color = Color(0xFF666666), fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = {
                        tab = "REDEEM"
                        scope.launch {
                            try {
                                val rows = Backend.loadRows("/rest/v1/redeem_code_requests?select=id,amount,redeem_email,status,redeem_code,admin_note,created_at,processed_at&user_id=eq.$userId&order=created_at.desc&limit=100", token)
                                redeemRequests = (0 until rows.length()).map { rows.getJSONObject(it) }
                            } catch (e: Exception) { note = e.message ?: "Redeem requests could not load." }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("🎁 GOOGLE PLAY REDEEM CODE — OPEN SEPARATE SECTION") }
                }
                item { Text("WITHDRAWAL HISTORY", color = Gold, fontWeight = FontWeight.Bold) }
                if (withdrawals.isEmpty()) item { Text("No withdrawal history yet.", color = Muted) }
                items(withdrawals) { row ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("- ₹${row.optString("amount", "0")}", color = Gold, fontWeight = FontWeight.Bold)
                                Text(row.optString("status", "pending").uppercase(), color = if (row.optString("status") == "approved") Color(0xFF58D68D) else Gold)
                            }
                            Text("Fee ₹${row.optString("fee_amount", "0")} · Payout ₹${row.optString("payout_amount", "0")}", color = Muted, fontSize = 11.sp)
                            Text("UPI: ${row.optString("upi_id", "—")}", color = Muted, fontSize = 11.sp)
                            Text("Reference: ${row.optString("payment_details", "—")}", color = Muted, fontSize = 11.sp)
                            if (!row.isNull("payment_proof_path")) Text("Payment proof uploaded", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        } else if (tab == "REDEEM") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { tab = "WITHDRAW" }) { Text("← BACK TO WITHDRAW", color = Gold) }
                        Spacer(Modifier.weight(1f))
                        Text("GOOGLE PLAY REDEEM", color = Gold, fontWeight = FontWeight.Black)
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Request Google Play Redeem Code", color = Color(0xFF171717), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text("Submit your request. The ESPORTX admin team will review it and deliver the code here after approval.", color = Color(0xFF666666), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                            OutlinedTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' } }, Modifier.fillMaxWidth().padding(top = 14.dp), label = { Text("Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                            OutlinedTextField(redeemEmail, { redeemEmail = it }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("Google account email") }, singleLine = true)
                            Button(onClick = {
                                scope.launch {
                                    if (numeric <= 0 || redeemEmail.trim().length < 3 || !android.util.Patterns.EMAIL_ADDRESS.matcher(redeemEmail.trim()).matches()) { note = "Valid amount aur Google account email enter karein."; return@launch }
                                    busy = true
                                    try {
                                        val result = JSONObject(Backend.rpc("create_redeem_code_request",token,JSONObject().put("p_amount",numeric).put("p_redeem_email",redeemEmail.trim())))
                                        val newBalance = result.optDouble("available_balance", Double.NaN)
                                        note = if (newBalance.isFinite()) "Redeem request submit ho gayi. ₹${String.format(java.util.Locale.US,"%.2f",numeric)} wallet se deduct ho gaye. Remaining balance: ₹${String.format(java.util.Locale.US,"%.2f",newBalance)}." else "Redeem request submit ho gayi aur amount wallet se deduct ho gaya."
                                        amount = ""; redeemEmail = ""
                                        onRefresh()
                                        val rows = Backend.loadRows("/rest/v1/redeem_code_requests?select=id,amount,redeem_email,status,redeem_code,admin_note,created_at,processed_at&user_id=eq.$userId&order=created_at.desc&limit=100",token)
                                        redeemRequests = (0 until rows.length()).map { rows.getJSONObject(it) }
                                        reloadLedger()
                                    } catch(e:Exception) { note = e.message ?: "Redeem request failed." }
                                    finally { busy = false }
                                }
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 14.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF079B78))) { Text(if(busy) "PLEASE WAIT..." else "SUBMIT REDEEM REQUEST", color = Color.White, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
                item { Text("MY REDEEM REQUESTS", color = Gold, fontWeight = FontWeight.Bold) }
                if (redeemRequests.isEmpty()) item { Text("No redeem requests yet.", color = Muted) }
                items(redeemRequests) { row ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(14.dp)) {
                            Text("₹${row.optString("amount","0")} · ${row.optString("status","pending").uppercase()}", color = Gold, fontWeight = FontWeight.Bold)
                            Text("Google account: ${row.optString("redeem_email","")}", color = Muted, fontSize = 11.sp)
                            if (row.optString("status") == "approved" && row.optString("redeem_code").isNotBlank()) {
                                Text("YOUR GOOGLE PLAY CODE", color = Color(0xFF08765B), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                                Text(row.optString("redeem_code"), color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 16.sp)
                                Text("Admin approved · ${row.optString("processed_at","")}", color = Muted, fontSize = 10.sp)
                            } else if (row.optString("status") == "rejected") Text(row.optString("admin_note","Request rejected."), color = Color(0xFFB3261E), fontSize = 12.sp)
                            else Text("Waiting for admin approval", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        if (note.isNotBlank() || busy) {
            Dialog(
                onDismissRequest = { if (!busy) note = "" },
                properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy)
            ) {
                Card(Modifier.fillMaxWidth().padding(horizontal = 24.dp).offset(y = 52.dp), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (busy) CircularProgressIndicator(color = Gold)
                        Text(if (busy) "PLEASE WAIT" else "ESPORTIX", color = Color(0xFF171717), fontWeight = FontWeight.Black, fontSize = 15.sp)
                        Text(note.ifBlank { "Processing..." }, color = Color(0xFF444444), fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        if (!busy) TextButton(onClick = { note = "" }) { Text("OK", color = Color(0xFF2864D8)) }
                    }
                }
            }
        }
    }



    // Premium edge-to-edge deposit payment screen.
    if (false && tab == "DEPOSIT" && depositStep == 2) {
        Dialog(
            onDismissRequest = { if (!busy) { depositStep = 1; note = "" } },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.radialGradient(
                            colors = listOf(Color(0xFF20233B), Color(0xFF11131D), Black),
                            radius = 1250f
                        )
                    )
                    .border(
                        2.dp,
                        androidx.compose.ui.graphics.Brush.sweepGradient(
                            listOf(
                                Color(0xFF00E5FF), Color(0xFF7C4DFF), Color(0xFFFF2D95),
                                Color(0xFFFFC107), Color(0xFF00E5FF)
                            )
                        ),
                        RoundedCornerShape(0.dp)
                    )
            ) {
                // Decorative edge rails are omitted here so the scrollable deposit content is the only measured child.
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { if (!busy) { depositStep = 1; note = "" } },
                            enabled = !busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Gold),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Gold.copy(alpha = 0.65f))
                        ) { Text("← BACK", fontWeight = FontWeight.Bold) }
                        Spacer(Modifier.weight(1f))
                        Text("ESPORTX", color = Gold, fontWeight = FontWeight.Black, fontSize = 17.sp)
                    }

                    Text(
                        "SECURE DEPOSIT",
                        color = Color.White,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(top = 22.dp)
                    )
                    Text(
                        "Scan the QR code and complete your UPI payment",
                        color = Muted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 5.dp)
                    )

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 22.dp)
                             .border(
                                1.5.dp,
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(Color(0xFF00D9FF), Color(0xFF9C55FF), Color(0xFFFF3D9A), Gold)
                                ),
                                RoundedCornerShape(22.dp)
                            ),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF191919))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("PAY EXACTLY", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "₹${"%.2f".format(total)}",
                                color = Gold,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(bottom = 14.dp)
                            )
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White)
                            ) {
                                Box(Modifier.padding(8.dp)) { UpiQrCode(total, paymentUpiId, paymentQrImageData) }
                            }
                            Text("SCAN & PAY WITH ANY UPI APP", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 15.dp))
                            Text("UPI ID", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 12.dp))
                            Text(paymentUpiId, color = Color(0xFF171717), fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
                        }
                    }

                    OutlinedTextField(
                        value = utr,
                        onValueChange = { utr = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                        placeholder = { Text("Enter UTR") },
                        label = { Text("UTR") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )

                    Button(
                        onClick = {
                            scope.launch {
                                if (numeric < 10 || numeric > 5000) {
                                    note = "Deposit amount ₹10 se ₹5,000 ke beech hona chahiye."
                                    return@launch
                                }
                                if (utr.trim().isBlank()) {
                                    note = "UTR compulsory hai. Payment ka UTR enter karein."
                                    return@launch
                                }
                                busy = true
                                note = ""
                                try {
                                    val body = JSONObject().put("user_id", userId).put("amount", numeric)
                                        .put("fee_amount", 0).put("paid_amount", numeric)
                                        .put("transaction_id", utr.trim()).put("utr", utr.trim()).put("status", "pending")
                                    val response = Backend.requestAsync("/rest/v1/deposits?select=id", token, "POST", body, "return=representation")
                                    val rows = JSONArray(response)
                                    if (rows.length() == 0) throw IOException("Deposit request was not created.")
                                    note = "Deposit request submitted. Admin UTR verification ke baad wallet credit hoga."
                                    utr = ""
                                    amount = ""
                                    proofUri = null
                                    depositStep = 1
                                    loadWalletHistory(token, userId, { deposits = it }, { withdrawals = it })
                                    reloadLedger()
                                } catch (e: Exception) {
                                    note = e.message ?: "Deposit request failed."
                                } finally {
                                    busy = false
                                    onRefresh()
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF171B2A), contentColor = Color.White),
                        border = androidx.compose.foundation.BorderStroke(
                            1.5.dp,
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(Color(0xFF00E5FF), Color(0xFF9C55FF), Color(0xFFFF3D9A), Gold)
                            )
                        )
                    ) {
                        Text(if (busy) "PLEASE WAIT..." else "CONFIRM DEPOSIT", color = Gold, fontWeight = FontWeight.Black)
                    }

                    OutlinedButton(
                        onClick = { if (!busy) { depositStep = 1; note = "" } },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Gold),
                        border = androidx.compose.foundation.BorderStroke(
                            1.5.dp,
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                listOf(Color(0xFF00E5FF), Color(0xFF9C55FF), Color(0xFFFF3D9A))
                            )
                        )
                    ) {
                        Text("EDIT AMOUNT", fontWeight = FontWeight.Bold)
                    }

                    if (note.isNotBlank() && depositStep == 2) {
                        Text(note, color = Color(0xFFFF7777), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                    }
                    Text("Enter your UTR after completing the payment. UTR is compulsory for deposit verification.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 14.dp, bottom = 12.dp))
                }
            }
        }
    }
}

private suspend fun loadWalletHistory(token: String, userId: String, updateDeposits: (List<JSONObject>) -> Unit, updateWithdrawals: (List<JSONObject>) -> Unit) {
    val deps = Backend.loadRows("/rest/v1/deposits?select=*&user_id=eq.$userId&order=created_at.desc&limit=100", token)
    val wds = Backend.loadRows("/rest/v1/withdrawals?select=*&user_id=eq.$userId&order=created_at.desc&limit=100", token)
    updateDeposits((0 until deps.length()).map { deps.getJSONObject(it) })
    updateWithdrawals((0 until wds.length()).map { wds.getJSONObject(it) })
}


private data class MyTournamentItem(
    val player: JSONObject,
    val tournament: JSONObject
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MyTournamentsScreen(token: String, userId: String) {
    var rows by remember { mutableStateOf(listOf<MyTournamentItem>()) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    suspend fun reload() {
        busy = true
        error = ""
        try {
            val players = Backend.loadRows(
                "/rest/v1/players?select=id,tournament_id,status,slot_number,created_at&user_id=eq.$userId&order=created_at.desc",
                token
            )
            val result = mutableListOf<MyTournamentItem>()
            for (i in 0 until players.length()) {
                val player = players.getJSONObject(i)
                val tid = player.optString("tournament_id")
                if (tid.isBlank() || tid == "null") continue
                val t = Backend.loadRows(
                    "/rest/v1/tournaments?select=id,name,sport,entry_fee,prize_pool,starts_at,status,map_name,per_kill,booyah_reward&id=eq.$tid&limit=1",
                    token
                )
                if (t.length() == 0) continue
                val tournament = t.getJSONObject(0)
                result.add(MyTournamentItem(player, tournament))
            }
            rows = result
        } catch (e: Exception) {
            error = e.message ?: "Could not load your tournaments."
        } finally {
            busy = false
        }
    }

    LaunchedEffect(token, userId) {
        reload()
        while (true) {
            delay(30_000L)
            reload()
        }
    }

    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("YOUR ARENA", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("MY TOURNAMENTS", color = Color(0xFF171717), fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 4.dp))
                Text("Track your registrations and match status", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("REGISTERED MATCHES", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            TextButton(onClick = { scope.launch { reload() } }, enabled = !busy) { Text("REFRESH", color = Gold) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 12.sp)
        if (!busy && rows.isEmpty() && error.isBlank()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("You have not joined any tournament yet.", color = Muted) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(rows) { item ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(item.tournament.optString("name", "Tournament"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(item.tournament.optString("sport", "").replace('_',' ').uppercase(), color = Gold, fontSize = 11.sp)
                        Text("Slot: ${item.player.optInt("slot_number", 0)}  ·  Status: ${item.player.optString("status", "pending").uppercase()}", color = Muted, fontSize = 11.sp)
                        Text("Entry ₹${item.tournament.optString("entry_fee", "0")}  ·  Prize ₹${item.tournament.optString("prize_pool", "0")}", color = Muted, fontSize = 11.sp)
                        Divider(color = Color(0xFF292929))
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.NotificationsScreen(token: String, userId: String, onOpenTournament: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf(listOf<JSONObject>()) }
    var banRows by remember { mutableStateOf(listOf<JSONObject>()) }
    var busy by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(true) }
    var match by remember { mutableStateOf(true) }
    var tournament by remember { mutableStateOf(true) }
    var room by remember { mutableStateOf(true) }
    var wallet by remember { mutableStateOf(true) }
    var announcements by remember { mutableStateOf(true) }

    suspend fun reload() {
        busy = true
        try {
            val data = Backend.loadRows("/rest/v1/user_notifications?select=id,title,body,notification_type,tournament_id,created_at,read_at&user_id=eq.$userId&order=created_at.desc&limit=50", token)
            rows = (0 until data.length()).map { data.getJSONObject(it) }
            try {
                val bans = Backend.rpc("get_player_ban_announcements", token, JSONObject())
                val banArray = JSONArray(bans)
                banRows = (0 until banArray.length()).map { banArray.getJSONObject(it) }
            } catch (_: Exception) { banRows = emptyList() }
            val prefs = Backend.loadRows("/rest/v1/user_notification_preferences?select=enabled,match_notifications,tournament_notifications,room_notifications,wallet_notifications,announcement_notifications&user_id=eq.$userId&limit=1", token)
            if (prefs.length() > 0) {
                val p = prefs.getJSONObject(0)
                enabled = p.optBoolean("enabled", true); match = p.optBoolean("match_notifications", true)
                tournament = p.optBoolean("tournament_notifications", true); room = p.optBoolean("room_notifications", true)
                wallet = p.optBoolean("wallet_notifications", true); announcements = p.optBoolean("announcement_notifications", true)
            }
        } catch (e: Exception) { note = e.message ?: "Notifications could not be loaded." }
        finally { busy = false }
    }
    LaunchedEffect(token, userId) { reload() }

    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("STAY IN THE LOOP", color = Muted, fontSize = 9.sp, letterSpacing = 1.3.sp)
                    Text("NOTIFICATION INBOX", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 4.dp))
                }
                Text("♢", color = Gold, fontSize = 28.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("YOUR UPDATES", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            TextButton(onClick = { scope.launch { reload() } }) { Text("REFRESH", color = Gold) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        if (note.isNotBlank()) Text(note, color = Gold, fontSize = 11.sp)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (rows.isEmpty() && banRows.isEmpty() && !busy) item { Text("No notifications yet.", color = Muted) }
            items(banRows) { item ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(13.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("🚫 Player Banned: " + item.optString("player_name", item.optString("ff_name", "Player")), color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (!item.optBoolean("is_read", false)) Text("NEW", color = Color(0xFFFFB52E), fontSize = 9.sp)
                        }
                        Text("FF Name: " + item.optString("ff_name", "Not added") + "\nUID: " + item.optString("ff_uid", "Not added") + "\nReason: " + item.optString("reason", ""), color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        Text(item.optString("created_at", ""), color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 6.dp))
                        if (!item.optBoolean("is_read", false)) TextButton(onClick = {
                            scope.launch {
                                try {
                                    Backend.rpc("mark_player_ban_announcement_read", token, JSONObject().put("p_announcement_id", item.optLong("id")))
                                    reload()
                                } catch (e: Exception) { note = e.message ?: "Could not mark announcement as read." }
                            }
                        }) { Text("MARK READ", color = Gold) }
                    }
                }
            }
            items(rows) { item ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(13.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.optString("title", "Notification"), color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (item.isNull("read_at")) Text("NEW", color = Color(0xFF58D68D), fontSize = 9.sp)
                        }
                        Text(item.optString("body", ""), color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        Text(item.optString("created_at", ""), color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 6.dp))
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    if (item.isNull("read_at")) {
                                        Backend.requestAsync("/rest/v1/user_notifications?id=eq.${item.optString("id")}&user_id=eq.$userId", token, "PATCH", JSONObject().put("read_at", java.time.Instant.now().toString()), "return=minimal")
                                    }
                                    reload()
                                    val tournamentId = item.optString("tournament_id")
                                    if (tournamentId.isNotBlank() && tournamentId != "null") onOpenTournament(tournamentId)
                                } catch (e: Exception) { note = e.message ?: "Could not open notification." }
                            }
                        }) { Text("OPEN", color = Gold) }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("NOTIFICATION PREFERENCES", color = Gold, fontWeight = FontWeight.Black)
                        PrefRow("All notifications", enabled) { enabled = it }
                        PrefRow("Match alerts", match) { match = it }
                        PrefRow("Tournament updates", tournament) { tournament = it }
                        PrefRow("Room details", room) { room = it }
                        PrefRow("Wallet activity", wallet) { wallet = it }
                        PrefRow("Announcements", announcements) { announcements = it }
                        Button(onClick = {
                            scope.launch {
                                try {
                                    val body = JSONObject().put("user_id", userId).put("enabled", enabled)
                                        .put("match_notifications", match).put("tournament_notifications", tournament)
                                        .put("room_notifications", room).put("wallet_notifications", wallet)
                                        .put("announcement_notifications", announcements)
                                    Backend.requestAsync("/rest/v1/user_notification_preferences?on_conflict=user_id", token, "POST", body, "resolution=merge-duplicates,return=minimal")
                                    note = "Notification preferences saved."
                                } catch (e: Exception) { note = e.message ?: "Settings save failed." }
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text("SAVE SETTINGS") }
                    }
                }
            }
        }
    }
}


@Composable
private fun ZoxyQrCode(qrUrl: String, qrData: String) {
    var bitmap by remember(qrUrl, qrData) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(qrUrl, qrData) { mutableStateOf(false) }
    LaunchedEffect(qrUrl, qrData) {
        bitmap = null
        failed = false
        try {
            bitmap = withContext(Dispatchers.IO) {
                if (qrUrl.isNotBlank()) {
                    val parsed = java.net.URL(qrUrl)
                    if (parsed.protocol != "https" || parsed.host !in setOf("zoxy.in", "www.zoxy.in")) throw IOException("Untrusted QR image host")
                    val connection = parsed.openConnection() as java.net.HttpURLConnection
                    connection.connectTimeout = 15000
                    connection.readTimeout = 15000
                    connection.requestMethod = "GET"
                    try {
                        if (connection.responseCode !in 200..299) throw IOException("Zoxy QR image unavailable")
                        connection.inputStream.use { BitmapFactory.decodeStream(it) }
                            ?: throw IOException("Invalid Zoxy QR image")
                    } finally { connection.disconnect() }
                } else {
                    val matrix = QRCodeWriter().encode(qrData, BarcodeFormat.QR_CODE, 512, 512)
                    Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply {
                        for (x in 0 until 512) for (y in 0 until 512) {
                            setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                        }
                    }
                }
            }
        } catch (_: Exception) { failed = true }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Box(Modifier.fillMaxWidth().height(258.dp).padding(14.dp), contentAlignment = Alignment.Center) {
            when {
                bitmap != null -> Image(bitmap!!.asImageBitmap(), contentDescription = "Official dynamic QR generated by Zoxy", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                failed -> Text("Zoxy QR load nahi hua. Secure checkout link use karein.", color = Color(0xFF20243A), fontSize = 12.sp)
                else -> CircularProgressIndicator(color = Color(0xFF2864D8))
            }
        }
    }
}

@Composable
private fun UpiQrCode(totalAmount: Double, upiId: String, qrImageData: String?) {
    val bitmap = remember(totalAmount, upiId, qrImageData) {
        val uploaded = try {
            val encoded = qrImageData?.substringAfter("base64,", qrImageData)?.takeIf { it.isNotBlank() }
            if (encoded == null) null else {
                val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) { null }
        uploaded ?: run {
            // Match the QR supplied for manual UPI payments; payer enters the exact amount shown above.
            val payload = Uri.Builder().scheme("upi").authority("pay").appendQueryParameter("pa", upiId).appendQueryParameter("pn", "MOHAMMAD MUSAIB").appendQueryParameter("am", String.format(java.util.Locale.US, "%.2f", totalAmount)).appendQueryParameter("cu", "INR").appendQueryParameter("tn", "ESPORTIX Wallet Deposit").build().toString()
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 360, 360)
            val pixels = IntArray(360 * 360)
            for (y in 0 until 360) for (x in 0 until 360) {
                pixels[y * 360 + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
            Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888).also { it.setPixels(pixels, 0, 360, 0, 0, 360, 360) }
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), modifier = Modifier.padding(top = 10.dp).border(3.dp, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF00BFEA), Color(0xFF063A83))), RoundedCornerShape(18.dp))) {
        Image(bitmap.asImageBitmap(), contentDescription = "ESPORTIX amount-specific UPI payment QR", modifier = Modifier.size(238.dp).padding(12.dp))
    }
}

@Composable
private fun PrefRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChecked(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f), fontSize = 12.sp)
        Checkbox(checked = checked, onCheckedChange = onChecked, colors = CheckboxDefaults.colors(checkedColor = Gold))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LeaderboardScreen(rows: List<JSONObject>, onRefresh: () -> Unit) {
    val totals = rows
        .groupBy { row -> row.optString("user_id").trim().ifBlank { row.optString("player_uid").trim() } }
        .filterKeys { it.isNotBlank() }
        .map { (_, values) -> values.first() to values.sumOf { it.optDouble("amount", 0.0) } }
        .sortedByDescending { it.second }.take(100)
    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 15.dp, vertical = 12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 13.dp)) {
            Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("HALL OF FAME", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Text("TOP PLAYERS", color = Color(0xFF171717), fontSize = 21.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 4.dp))
                    Text("The players leading the ESPORTIX arena", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Text("♛", color = Gold, fontSize = 31.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("TOP EARNERS", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("↻ REFRESH LEADERBOARD", color = Gold, fontSize = 10.sp) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (totals.isEmpty()) item { Text("No tournament winnings recorded yet.", color = Muted, fontSize = 12.sp) }
            items(totals.size) { index ->
                val item = totals[index]
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(when (index) { 0 -> "🥇"; 1 -> "🥈"; 2 -> "🥉"; else -> "#${index + 1}" }, fontSize = 20.sp, fontWeight = FontWeight.Black, color = Gold)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(item.first.optString("player_name", "Player"), color = Color.White, fontWeight = FontWeight.Bold)
                            Text("UID: " + item.first.optString("player_uid", "-"), color = Muted, fontSize = 10.sp)
                        }
                        Text("₹" + String.format("%.2f", item.second), color = Gold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.EarnScreen(
    userId: String,
    onInvite: () -> Unit,
    onWatchEarn: () -> Unit
) {
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(15.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Invite Friends & Rewards", color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onInvite).padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("👥  INVITE FRIENDS", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    Text("View your invites, personal link and rewards", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                }
                Text("›", color = Gold, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Referral rewards will start after the official reward programme launch.", color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onWatchEarn).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("▶  WATCH & EARN", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Watch videos and earn rewards", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                }
                Text("›", color = Muted, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.InviteFriendsScreen(
    token: String,
    userId: String,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val referralLink = "https://elite-ff-website.vercel.app/?ref=" + java.net.URLEncoder.encode(userId, "UTF-8")
    var inviteCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    suspend fun refreshInvites() {
        loading = true
        error = ""
        try {
            val result = JSONObject(Backend.rpc("get_my_referral_stats", token, JSONObject()))
            inviteCount = result.optInt("total_invites", 0)
        } catch (e: Exception) {
            error = e.message ?: "Invite count load nahi ho saka."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(token, userId) { refreshInvites() }

    Column(
        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack, colors = ButtonDefaults.outlinedButtonColors(contentColor = Gold)) {
                Text("← BACK", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            Text("ESPORTIX", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Black)
        }
        Text("INVITE FRIENDS", color = Color(0xFF171717), fontSize = 23.sp, fontWeight = FontWeight.Black)
        Text("Invite friends using your personal link and track successful sign-ups.", color = Muted, fontSize = 12.sp)

        Card(
            modifier = Modifier.fillMaxWidth().border(1.dp, Gold.copy(alpha = 0.55f), RoundedCornerShape(20.dp)),
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("TOTAL INVITES", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text(if (loading) "…" else inviteCount.toString(), color = Gold, fontSize = 48.sp, fontWeight = FontWeight.Black)
                Text("Players joined through your link", color = Muted, fontSize = 11.sp)
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                TextButton(onClick = { scope.launch { refreshInvites() } }, enabled = !loading) {
                    Text(if (loading) "LOADING…" else "REFRESH COUNT", color = Gold)
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("YOUR INVITE LINK", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(referralLink, color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ESPORTIX Invite Link", referralLink))
                            android.widget.Toast.makeText(context, "Invite link copied!", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) { Text("COPY", fontWeight = FontWeight.Black, fontSize = 11.sp) }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("REWARDS EARNED", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Text("₹0", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Text("Rewards are not active yet. Referral rewards will be announced in a future update; no amount is credited now.", color = Muted, fontSize = 11.sp)
                Text("REWARD PROGRAMME: COMING SOON", color = Color(0xFF58D68D), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.WatchEarnScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("WATCH & EARN", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("▶", color = Gold, fontSize = 42.sp)
                Text("COMING SOON", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp))
                Text("Watch & Earn feature is under development. Stay tuned!", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("← BACK TO EARN", color = Gold) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SupportScreen(token: String, userId: String) {
    var conversationId by remember { mutableStateOf<String?>(null) }
    var messages by remember { mutableStateOf(listOf<JSONObject>()) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var supportError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refreshChat() {
        try {
            if (conversationId.isNullOrBlank()) {
                val rows = Backend.loadRows(
                    "/rest/v1/support_conversations?select=id,status&user_id=eq.$userId&status=neq.closed&order=last_message_at.desc&limit=1",
                    token
                )
                conversationId = if (rows.length() > 0) rows.getJSONObject(0).optString("id").takeIf { it.isNotBlank() } else null
            }
            val id = conversationId
            messages = if (id.isNullOrBlank()) emptyList() else {
                val rows = Backend.loadRows(
                    "/rest/v1/support_messages?select=id,sender_role,content,created_at&conversation_id=eq.$id&order=created_at.asc&limit=150",
                    token
                )
                (0 until rows.length()).map { rows.getJSONObject(it) }
            }
            supportError = ""
        } catch (e: Exception) {
            supportError = e.message ?: "Chat load nahi ho saki."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(token, userId) {
        refreshChat()
        while (true) {
            delay(6000)
            refreshChat()
        }
    }

    Column(
        Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)),
            shape = RoundedCornerShape(17.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("ESPORTX PLAYER CARE", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                Text("CUSTOMER SUPPORT", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text("Tournament, deposit, withdrawal aur account help ke liye yahan message karein.", color = Color.White, fontSize = 11.sp)
                Text("Deposit: normally 10–15 minutes · Withdrawal: normally within 24 hours", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Support chat · Aapki conversation admin team ko bhi visible hai.", color = Muted, fontSize = 10.sp)
        if (loading && messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Gold)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 5.dp)
            ) {
                items(messages) { item ->
                    val role = item.optString("sender_role")
                    val mine = role == "user"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                        Card(
                            modifier = Modifier.widthIn(max = 310.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (mine) Color(0xFF3B2D06) else Panel
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Text(
                                    when (role) { "user" -> "YOU"; "admin" -> "ESPORTX TEAM"; else -> "ESPORTX SUPPORT" },
                                    color = Gold, fontSize = 8.sp, fontWeight = FontWeight.Black
                                )
                                Text(item.optString("content"), color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
                if (messages.isEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                            Text("Assalamualaikum! ESPORTX Support mein welcome. Apni problem yahan likhein.", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                }
            }
        }
        if (supportError.isNotBlank()) Text(supportError, color = Color(0xFFFF7777), fontSize = 10.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(1000) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Apna message likhein…", color = Muted) },
                maxLines = 4,
                enabled = !sending,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Gold,
                    unfocusedBorderColor = Color(0xFF444444),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
            Button(
                enabled = draft.isNotBlank() && !sending,
                onClick = {
                    val text = draft.trim()
                    if (text.isNotEmpty()) scope.launch {
                        sending = true
                        supportError = ""
                        try {
                            val result = Backend.sendSupportMessage(token, text, conversationId)
                            conversationId = result.optString("conversation_id").takeIf { it.isNotBlank() }
                            draft = ""
                            refreshChat()
                        } catch (e: Exception) {
                            supportError = e.message ?: "Message send nahi hua."
                        } finally { sending = false }
                    }
                },
                modifier = Modifier.height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp)
            ) {
                Text(if (sending) "…" else "SEND", fontWeight = FontWeight.Black, fontSize = 11.sp)
            }
        }
        Text("Password, OTP ya bank PIN kabhi share na karein.", color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TermsScreen() {
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("ESPORTIX POLICIES", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                Text("TERMS & CONDITIONS", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 5.dp))
            }
        }
        Text("Please read these terms carefully before joining tournaments or using wallet services on ESPORTIX.", color = Muted, fontSize = 12.sp)
        val terms = listOf(
            "1. ACCOUNT & RESPONSIBILITY" to "You are responsible for keeping your account login details secure and for all activity carried out through your account. Keep your profile and Free Fire player details accurate and up to date. For account security and fraud prevention, ESPORTIX records your device model, Android version, IP address and login activity when you sign in; this information is visible only to authorised administrators. Do not create duplicate accounts or use another person's account.",
            "2. TOURNAMENTS & FAIR PLAY" to "Players must follow the rules announced for each tournament and provide the correct Free Fire name and UID. Cheating, hacking, teaming where prohibited, abusive behaviour, match manipulation, or sharing private room details may lead to disqualification or account restrictions. Tournament slots and participation are subject to successful registration and the required player payments.",
            "3. WALLET, PAYMENTS, REWARDS, AND WITHDRAWALS" to "Deposits, bonuses, winnings, referral rewards, and withdrawals are shown in the app wallet and transaction history for user convenience. Withdrawals may be reviewed for eligibility, fraud checks, payment processing, tournament-result verification, and compliance. ESPORTIX may reverse, hold, or reject rewards or withdrawals connected to cheating, duplicate accounts, invalid details, suspicious activity, chargebacks, or rule violations.",
            "4. ELIGIBILITY AND LOCAL LAWS" to "You may use ESPORTIX only if you are legally eligible to participate in online gaming contests in your state, country, or region. Do not use ESPORTIX where paid gaming contests, rewards, or withdrawals are restricted or prohibited by applicable law.",
            "5. ROOM DETAILS & NOTIFICATIONS" to "Tournament room ID and password are intended only for registered participants. Do not share them with other people or publish them. Room details may be released close to the scheduled match time and remain subject to tournament rules.",
            "6. SUPPORT & UPDATES" to "For questions about your account, tournament, payment, or withdrawal, contact the support channel shown in the app. These terms may be updated when app features, tournament rules, or applicable requirements change."
        )
        terms.forEach { (heading, body) ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(14.dp)) {
                    Text(heading, color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(body, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
                }
            }
        }
        Text("By using ESPORTIX, you confirm that you have read and agree to follow these terms and the rules displayed for each tournament.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ContactScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("ESPORTIX PLAYER CARE", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                Text("CONTACT SUPPORT", color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 5.dp))
                Text("Tournament, wallet, deposit ya withdrawal issue ke liye support team ko message karein.", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("TELEGRAM SUPPORT", color = Gold, fontWeight = FontWeight.Bold)
                Text("@NocTyx001", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(top = 5.dp))
                Text("Please include your registered email and transaction reference when contacting support. Never share your password or OTP.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
            }
        }
        Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/NocTyx001"))) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
            Text("OPEN TELEGRAM SUPPORT", fontWeight = FontWeight.Black)
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("BACK TO PROFILE", color = Gold) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.PlayerProfileScreen(email: String, username: String, canSetUsername: Boolean, userId: String, publicUid: String, balance: String, played: Int, kills: Int, earnings: String, totalDeposit: String, onSetUsername: (String) -> Unit, onSettings: () -> Unit, onSupport: () -> Unit, onTerms: () -> Unit, onContact: () -> Unit, onMyMatches: () -> Unit, onNotifications: () -> Unit, onLogout: () -> Unit) {
    var legacyUsernameInput by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("MY PROFILE", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111111)),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().border(
                1.dp,
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFF00F5FF), Color(0xFF8B35FF), Color(0xFFFF2B9D), Color(0xFFFFB52E), Color(0xFF00FF9D), Color(0xFF00F5FF))
                ),
                RoundedCornerShape(18.dp)
            )
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    Text("USERNAME", color = Muted, fontSize = 10.sp, letterSpacing = 0.5.sp)
                    Text(username.ifBlank { "Not set" }, color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                }
                if (username.isBlank() && canSetUsername) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("SET YOUR USERNAME", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = legacyUsernameInput,
                            onValueChange = { legacyUsernameInput = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(20) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Choose username") },
                            singleLine = true
                        )
                        Text("3-20 characters. Ek baar confirm karne ke baad username change nahi hoga.", color = Muted, fontSize = 10.sp)
                        Button(
                            onClick = { onSetUsername(legacyUsernameInput) },
                            enabled = Regex("^[A-Za-z0-9_]{3,20}$").matches(legacyUsernameInput),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                            shape = RoundedCornerShape(9.dp)
                        ) { Text("CONFIRM USERNAME", fontWeight = FontWeight.Black) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("UID", color = Muted, fontSize = 10.sp, letterSpacing = 0.5.sp)
                        Text(publicUid.ifBlank { "------" }, color = Gold, fontSize = 19.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 4.dp))
                    }
                    Column(Modifier.weight(1.4f)) {
                        Text("GMAIL", color = Muted, fontSize = 10.sp, letterSpacing = 0.5.sp)
                        Text(email.ifBlank { "-" }, color = Color(0xFF171717), fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Divider(color = Color(0xFF292929))
                Text("PLAYER STATISTICS", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Black)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard("MATCHES PLAYED", played.toString(), Modifier.weight(1f))
                    StatCard("TOTAL KILLED", kills.toString(), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard("AMOUNT WON", earnings, Modifier.weight(1f))
                    StatCard("TOTAL DEPOSIT", totalDeposit, Modifier.weight(1f))
                }
                ProfileInfoRow("BALANCE", balance, valueColor = Gold, emphasized = true)

                Text("ACCOUNT", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
                ProfileActionButton("🏆  MY TOURNAMENTS", "View your registered matches", onMyMatches)
                ProfileActionButton("👤  ACCOUNT SETTINGS", "Manage account name, email address and password", onSettings)
                Text("HELP & SETTINGS", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
                ProfileActionButton("🔔  NOTIFICATIONS", "Inbox and notification preferences", onNotifications)
                ProfileActionButton("📜  TERMS & CONDITIONS", null, onTerms)
                ProfileActionButton("💬  CUSTOMER SUPPORT", null, onSupport)
                ProfileActionButton("✉️  CONTACT", "Contact ESPORTIX support", onContact)
                OutlinedButton(
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(9.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF444444))
                ) { Text("LOGOUT", color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ProfileLandingScreen(onMyProfile: () -> Unit, onLogout: () -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("SETTING", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        ProfileActionButton("👤  MY PROFILE", "Manage your name, email address and password", onMyProfile)
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF444444))) {
            Text("LOGOUT", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AccountSettingsScreen(email: String, initialName: String, initialMobile: String, onBack: () -> Unit, onSave: (String, String, String, String) -> Unit) {
    var accountName by remember { mutableStateOf(initialName) }
    var mobileNumber by remember { mutableStateOf(initialMobile) }
    var newEmail by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("SETTING", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text("ACCOUNT SETTINGS", color = Color(0xFF171717), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text("Current email: $email", color = Muted, fontSize = 11.sp)
        OutlinedTextField(value = accountName, onValueChange = { accountName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Account name") }, singleLine = true)
        OutlinedTextField(value = mobileNumber, onValueChange = { mobileNumber = it.filter { ch -> ch.isDigit() }.take(10) }, modifier = Modifier.fillMaxWidth(), label = { Text("Mobile number (10 digits)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        OutlinedTextField(value = newEmail, onValueChange = { newEmail = it }, modifier = Modifier.fillMaxWidth(), label = { Text("New email address (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(value = newPassword, onValueChange = { newPassword = it }, modifier = Modifier.fillMaxWidth(), label = { Text("New password (optional)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(value = confirmPassword, onValueChange = { confirmPassword = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Confirm new password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Text("Email change ke liye confirmation email aayegi. Password kam az kam 10 characters ka hona chahiye.", color = Muted, fontSize = 11.sp)
        Button(onClick = {
            if (newPassword.isNotBlank() && newPassword != confirmPassword) return@Button
            if (mobileNumber.filter { it.isDigit() }.length != 10) return@Button
            onSave(accountName, mobileNumber, newEmail, newPassword)
            newPassword = ""; confirmPassword = ""
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold), shape = RoundedCornerShape(10.dp)) {
            Text("SAVE ACCOUNT SETTINGS", color = Color.Black, fontWeight = FontWeight.Black)
        }
        if (newPassword.isNotBlank() && newPassword != confirmPassword) Text("Passwords match nahi karte.", color = Color(0xFFFF7777), fontSize = 11.sp)
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("BACK TO PROFILE", color = Gold) }
    }
}

@Composable
private fun ProfileInfoRow(label: String, value: String, valueColor: Color = Color.White, emphasized: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .border(width = 0.dp, color = Color.Transparent)
    ) {
        Text(label, color = Muted, fontSize = 10.sp, letterSpacing = 0.5.sp)
        Text(
            value,
            color = valueColor,
            fontSize = if (emphasized) 18.sp else 14.sp,
            fontWeight = if (emphasized) FontWeight.Black else FontWeight.Medium,
            modifier = Modifier.padding(top = 4.dp)
        )
        Divider(color = Color(0xFF292929), modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ProfileActionButton(title: String, subtitle: String?, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(9.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Gold)
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(title, color = Gold, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun NativeBottomNav(current: String, onPage: (String) -> Unit) {
    val pages = listOf("HOME" to "⌂", "MATCHES" to "⚔", "TOP" to "♛", "EARN" to "↗", "PROFILE" to "●")
    Row(
        Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding()
            .padding(horizontal = 7.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        pages.forEach { (id, glyph) ->
            val selected = current == id
            Column(
                Modifier.weight(1f).clickable { onPage(id) }
                    .background(if (selected) Color(0xFFFFF4CC) else Color.Transparent, RoundedCornerShape(13.dp))
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(glyph, color = if (selected) Gold else Color(0xFF777777), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(id, color = if (selected) Gold else Color(0xFF777777), fontSize = 8.sp, fontWeight = if (selected) FontWeight.Black else FontWeight.Medium, letterSpacing = 0.4.sp)
            }
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(title, color = Muted, fontSize = 9.sp)
            Text(value, color = Gold, fontWeight = FontWeight.Black, fontSize = 16.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

@Composable
private fun Metric(title: String, value: String) {
    Column {
        Text(title, color = Muted, fontSize = 9.sp)
        Text(value, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
