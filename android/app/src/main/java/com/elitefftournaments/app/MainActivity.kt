package com.elitefftournaments.app

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Gold = Color(0xFFFFC107)
private val Black = Color(0xFF080808)
private val Panel = Color(0xFF151515)
private val Muted = Color(0xFFAAAAAA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 8, 8)
        window.navigationBarColor = android.graphics.Color.rgb(8, 8, 8)
        setContent { EsporTixApp() }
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
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = try { JSONObject(text).optString("message", text) } catch (_: Exception) { text }
                throw IOException(message.ifBlank { "Server error ${response.code}" })
            }
            return text
        }
    }

    suspend fun signIn(email: String, password: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
        JSONObject(request("/auth/v1/token?grant_type=password", method = "POST", body = body))
    }

    suspend fun signUp(email: String, password: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
        JSONObject(request("/auth/v1/signup", method = "POST", body = body))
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
        request("/auth/v1/recover", method = "POST", body = JSONObject().put("email", email))
    }
}

@Composable
private fun EsporTixApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("esportix_native_session", android.content.Context.MODE_PRIVATE) }
    var token by remember { mutableStateOf(prefs.getString("access_token", null)) }
    var userId by remember { mutableStateOf(prefs.getString("user_id", null).orEmpty()) }
    var email by remember { mutableStateOf(prefs.getString("email", null).orEmpty()) }
    var refreshToken by remember { mutableStateOf(prefs.getString("refresh_token", null).orEmpty()) }
    var pageLoading by remember { mutableStateOf(false) }
    var authMode by remember { mutableStateOf("LOGIN") }
    var page by remember { mutableStateOf("HOME") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wallet by remember { mutableStateOf("—") }
    var tournaments by remember { mutableStateOf(listOf<JSONObject>()) }
    var leaderboard by remember { mutableStateOf(listOf<JSONObject>()) }
    var ffName by remember { mutableStateOf("") }
    var ffUid by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun loadAppData(activeToken: String, activeUserId: String) {
        scope.launch {
            busy = true
            message = ""
            try {
                val walletRows = Backend.loadRows("/rest/v1/wallets?select=balance&user_id=eq.$activeUserId&limit=1", activeToken)
                wallet = if (walletRows.length() > 0) "₹" + walletRows.getJSONObject(0).optDouble("balance", 0.0).let { String.format("%.2f", it) } else "₹0.00"
                val matches = Backend.loadRows("/rest/v1/tournaments?select=*&order=starts_at.desc&limit=50", activeToken)
                tournaments = (0 until matches.length()).map { matches.getJSONObject(it) }
                val profile = Backend.loadRows("/rest/v1/profiles?select=ff_name,ff_uid&id=eq.$activeUserId&limit=1", activeToken)
                if (profile.length() > 0) {
                    ffName = profile.getJSONObject(0).optString("ff_name")
                    ffUid = profile.getJSONObject(0).optString("ff_uid")
                }
                val ranks = Backend.loadRows("/rest/v1/leaderboard_winnings?select=user_id,player_name,player_uid,amount&limit=500", activeToken)
                leaderboard = (0 until ranks.length()).map { ranks.getJSONObject(it) }
            } catch (e: Exception) {
                message = e.message ?: "Data load failed"
            } finally { busy = false }
        }
    }

    LaunchedEffect(Unit) {
        if (!token.isNullOrBlank() && refreshToken.isNotBlank()) {
            try {
                val refreshed = Backend.refreshSession(refreshToken)
                token = refreshed.optString("access_token", token)
                refreshToken = refreshed.optString("refresh_token", refreshToken)
                prefs.edit().putString("access_token", token).putString("refresh_token", refreshToken).apply()
            } catch (_: Exception) {
                prefs.edit().clear().apply()
                token = null; refreshToken = ""; userId = ""; email = ""
            }
        }
    }

    LaunchedEffect(token, userId) {
        if (!token.isNullOrBlank() && userId.isNotBlank()) loadAppData(token!!, userId)
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Gold, background = Black, surface = Panel, onPrimary = Color.Black,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Surface(Modifier.fillMaxSize(), color = Black) {
            if (token.isNullOrBlank() || userId.isBlank()) {
                AuthScreen(
                    mode = authMode, email = emailInput, password = passwordInput,
                    message = message, busy = busy,
                    onEmail = { emailInput = it }, onPassword = { passwordInput = it },
                    onMode = { authMode = it; message = "" },
                    onSubmit = {
                        scope.launch {
                            busy = true; message = ""
                            try {
                                val result = if (authMode == "LOGIN") Backend.signIn(emailInput.trim(), passwordInput)
                                             else Backend.signUp(emailInput.trim(), passwordInput)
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
                                        email = user.optString("email", emailInput.trim())
                                        prefs.edit().putString("access_token", token).putString("refresh_token", refreshToken).putString("user_id", userId).putString("email", email).apply()
                                    }
                                }
                            } catch (e: Exception) { message = e.message ?: "Authentication failed" }
                            finally { busy = false }
                        }
                    }
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ESPORTIX", color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Text("FOUNDER · MALIK MUSAIB", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                        }
                        Text(if (busy) "SYNCING…" else "● ONLINE", color = if (busy) Gold else Color(0xFF58D68D), fontSize = 10.sp)
                    }
                    if (message.isNotBlank()) Text(message, color = Gold, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 12.sp)
                    when (page) {
                        "HOME" -> HomeScreen(wallet, tournaments.size, onNavigate = { page = it })
                        "MATCHES" -> MatchesScreen(tournaments, busy, token!!, onRefresh = { loadAppData(token!!, userId) }, onJoin = { tournamentId, slot ->
                            val resultText = Backend.rpc("join_tournament_with_wallet", token!!,
                                JSONObject().put("p_tournament_id", tournamentId).put("p_slot_number", slot))
                            val resultJson = try {
                                val arr = JSONArray(resultText)
                                if (arr.length() > 0) arr.getJSONObject(0) else JSONObject()
                            } catch (_: Exception) { JSONObject(resultText) }
                            loadAppData(token!!, userId)
                            "Payment successful! ₹${resultJson.optDouble("charged", 0.0)} charged. Slot ${resultJson.optInt("slot_number", slot)} · ${resultJson.optString("team_status", "confirmed").uppercase()}"
                        })
                        "WALLET" -> WalletScreen(token!!, userId, wallet, onRefresh = { loadAppData(token!!, userId) }, onStatus = { message = it })
                        "TOP" -> LeaderboardScreen(leaderboard)
                        "MY_MATCHES" -> MyTournamentsScreen(token!!, userId)
                        "NOTIFICATIONS" -> NotificationsScreen(token!!, userId)
                        else -> ProfileScreen(email, ffName, ffUid, onName = { ffName = it }, onUid = { ffUid = it }, onSave = {
                            scope.launch {
                                busy = true
                                try { Backend.saveProfile(token!!, userId, ffName.trim(), ffUid.trim()); message = "Free Fire details saved." }
                                catch (e: Exception) { message = e.message ?: "Save failed" }
                                finally { busy = false }
                            }
                        }, onMyMatches = { page = "MY_MATCHES" }, onNotifications = { page = "NOTIFICATIONS" }, onLogout = {
                            prefs.edit().clear().apply(); token = null; refreshToken = ""; userId = ""; email = ""; page = "HOME"
                        })
                    }
                    Spacer(Modifier.weight(1f))
                    NativeBottomNav(page) { page = it }
                }
            }
        }
    }
}

@Composable
private fun AuthScreen(mode: String, email: String, password: String, message: String, busy: Boolean,
                       onEmail: (String) -> Unit, onPassword: (String) -> Unit, onMode: (String) -> Unit, onSubmit: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Black).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("ESPORTIX", color = Gold, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp)
        Text("PLAY  ·  COMPETE  ·  WIN", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 8.dp, bottom = 34.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp)) {
                Text(if (mode == "LOGIN") "WELCOME BACK" else "CREATE ACCOUNT", color = Gold, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(email, onEmail, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(password, onPassword, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (message.isNotBlank()) Text(message, color = Gold, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                Button(onClick = onSubmit, enabled = !busy && email.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth().padding(top = 18.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) {
                    Text(if (busy) "PLEASE WAIT…" else if (mode == "LOGIN") "LOGIN" else "CREATE ACCOUNT", fontWeight = FontWeight.Black)
                }
                TextButton(onClick = { onMode(if (mode == "LOGIN") "SIGNUP" else "LOGIN") }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (mode == "LOGIN") "NEW HERE?  CREATE ACCOUNT" else "ALREADY REGISTERED?  LOGIN", color = Gold)
                }
                TextButton(onClick = { onMode("RESET") }, modifier = Modifier.fillMaxWidth()) { Text("Forgot password?", color = Muted, fontSize = 11.sp) }
            }
        }
        if (mode == "RESET") {
            TextButton(onClick = onSubmit, modifier = Modifier.fillMaxWidth()) { Text("SEND PASSWORD RESET EMAIL", color = Gold) }
        }
        Text("ORIGINAL ESPORTIX ANDROID EXPERIENCE", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 22.dp))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.HomeScreen(wallet: String, matchCount: Int, onNavigate: (String) -> Unit) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text("OFFICIAL TOURNAMENT ARENA", color = Gold, fontSize = 10.sp, letterSpacing = 1.6.sp)
                    Text("Welcome to ESPORTIX", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 9.dp))
                    Text("Play tournaments, compete with players and manage your wallet.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onNavigate("MY_MATCHES") }, modifier = Modifier.weight(1f)) { Text("MY MATCHES", color = Gold, fontSize = 10.sp) }
                        OutlinedButton(onClick = { onNavigate("NOTIFICATIONS") }, modifier = Modifier.weight(1f)) { Text("INBOX", color = Gold, fontSize = 10.sp) }
                    }
                }
            }
        }
        item { Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(20.dp)) {
                Text("AVAILABLE BALANCE", color = Muted, fontSize = 11.sp)
                Text(wallet, color = Gold, fontSize = 32.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onNavigate("WALLET") }, colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text("DEPOSIT", color = Color.Black) }
                    OutlinedButton(onClick = { onNavigate("WALLET") }) { Text("WITHDRAW", color = Color.White) }
                }
            }
        } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("MATCHES", matchCount.toString(), Modifier.weight(1f))
            StatCard("PLATFORM", "ANDROID", Modifier.weight(1f))
        } }
        item { Text("GAME MODES", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        items(listOf("BATTLE ROYALE", "CLASH SQUAD", "LONE WOLF")) { mode ->
            Card(Modifier.fillMaxWidth().clickable { onNavigate("MATCHES") }, colors = CardDefaults.cardColors(containerColor = Panel)) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("✦", color = Gold, fontSize = 22.sp, modifier = Modifier.padding(end = 14.dp))
                    Text(mode, color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f)); Text("VIEW ›", color = Gold, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MatchesScreen(
    matches: List<JSONObject>, busy: Boolean, token: String,
    onRefresh: () -> Unit, onJoin: suspend (String, Int) -> String
) {
    var selectedMatch by remember { mutableStateOf<JSONObject?>(null) }
    var totalSlots by remember { mutableIntStateOf(0) }
    var occupiedSlots by remember { mutableStateOf(setOf<Int>()) }
    var selectedSlot by remember { mutableIntStateOf(0) }
    var slotMessage by remember { mutableStateOf("") }
    var rulesAccepted by remember { mutableStateOf(false) }
    var loadingSlots by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MATCHES", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("REFRESH", color = Gold) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        if (matches.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No tournaments available right now.", color = Muted) }
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(matches) { match ->
                val matchId = match.optString("id")
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(match.optString("title", match.optString("name", "Tournament")), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(match.optString("sport", "Tournament").replace('_', ' ').uppercase(), color = Gold, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Metric("ENTRY", "₹" + match.optString("entry_fee", "0"))
                            Metric("PRIZE", "₹" + match.optString("prize_pool", "0"))
                            Metric("STATUS", match.optString("status", "open").uppercase())
                        }
                        Text(match.optString("starts_at", "Schedule to be announced"), color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
                        Button(
                            onClick = {
                                selectedMatch = match
                                selectedSlot = 0
                                rulesAccepted = false
                                slotMessage = ""
                                loadingSlots = true
                                scope.launch {
                                    try {
                                        val raw = Backend.rpc("get_tournament_slot_status", token, JSONObject().put("p_tournament_id", matchId))
                                        val status = try {
                                            val arr = JSONArray(raw)
                                            if (arr.length() > 0) arr.getJSONObject(0) else JSONObject()
                                        } catch (_: Exception) { JSONObject(raw) }
                                        totalSlots = status.optInt("total_slots", 0)
                                        val occupied = status.optJSONArray("occupied_slots")
                                        occupiedSlots = if (occupied == null) emptySet() else (0 until occupied.length()).mapNotNull { occupied.optInt(it).takeIf { n -> n > 0 } }.toSet()
                                        if (status.optBoolean("is_registered")) slotMessage = "You are already registered in this tournament."
                                        else if (totalSlots == 0) slotMessage = "Slot capacity is not available."
                                    } catch (e: Exception) { slotMessage = e.message ?: "Could not load slots." }
                                    finally { loadingSlots = false }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)
                        ) { Text("VIEW SLOTS / JOIN", fontWeight = FontWeight.Black) }
                    }
                }
            }
        }
    }

    if (selectedMatch != null) {
        AlertDialog(
            onDismissRequest = { if (!joining) selectedMatch = null },
            containerColor = Panel,
            title = { Text("SELECT YOUR SLOT", color = Gold, fontWeight = FontWeight.Black) },
            text = {
                Column {
                    Text(selectedMatch?.optString("title", "Tournament") ?: "Tournament", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if (loadingSlots) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
                    else if (totalSlots > 0 && slotMessage.isBlank()) {
                        Text("Available slots: ${(1..totalSlots).count { it !in occupiedSlots }} / $totalSlots", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(Modifier.heightIn(max = 230.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items((1..totalSlots).toList()) { slot ->
                                val occupied = slot in occupiedSlots
                                val chosen = slot == selectedSlot
                                OutlinedButton(
                                    onClick = { selectedSlot = slot },
                                    enabled = !occupied,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (chosen) Gold else Color.Transparent,
                                        contentColor = if (chosen) Color.Black else Color.White,
                                        disabledContentColor = Muted
                                    )
                                ) { Text(if (occupied) "SLOT $slot · FULL" else if (chosen) "SLOT $slot · SELECTED" else "SLOT $slot") }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = rulesAccepted, onCheckedChange = { rulesAccepted = it }, colors = CheckboxDefaults.colors(checkedColor = Gold))
                            Text("I agree to tournament rules", color = Muted, fontSize = 11.sp)
                        }
                    }
                    if (slotMessage.isNotBlank()) Text(slotMessage, color = Gold, fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val tournamentId = selectedMatch?.optString("id").orEmpty()
                        scope.launch {
                            joining = true
                            slotMessage = "Processing wallet payment…"
                            try {
                                slotMessage = onJoin(tournamentId, selectedSlot)
                                selectedMatch = null
                            } catch (e: Exception) { slotMessage = e.message ?: "Tournament join failed." }
                            finally { joining = false }
                        }
                    },
                    enabled = !loadingSlots && !joining && selectedSlot > 0 && rulesAccepted && selectedSlot !in occupiedSlots && slotMessage.isBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)
                ) { Text(if (joining) "PROCESSING…" else "JOIN & PAY") }
            },
            dismissButton = { TextButton(onClick = { if (!joining) selectedMatch = null }) { Text("CLOSE", color = Muted) } }
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.WalletScreen(token: String, userId: String, balance: String, onRefresh: () -> Unit, onStatus: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf("") }
    var utr by remember { mutableStateOf("") }
    var upi by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("DEPOSIT") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var deposits by remember { mutableStateOf(listOf<JSONObject>()) }
    var withdrawals by remember { mutableStateOf(listOf<JSONObject>()) }
    var proofUri by remember { mutableStateOf<Uri?>(null) }
    var statementFor by remember { mutableStateOf("") }
    val screenshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { proofUri = it }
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
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Could not read selected PDF.")
                    if (bytes.size > 5*1024*1024) throw IOException("PDF maximum size is 5 MB.")
                    val path = "$userId/$statementFor/${System.currentTimeMillis()}.pdf"
                    Backend.uploadObject("withdrawal-bank-statements", path, bytes, "application/pdf", token)
                    Backend.rpc("submit_withdrawal_bank_statement", token, JSONObject().put("p_withdrawal_id", statementFor).put("p_file_path", path))
                    note = "Bank statement PDF successfully submitted."
                    loadWalletHistory(token, userId, { deposits = it.first }, { withdrawals = it.second })
                } catch (e: Exception) { note = e.message ?: "PDF upload failed." }
                finally { busy = false; statementFor = "" }
            }
        }
    }

    LaunchedEffect(token, userId) { loadWalletHistory(token, userId, { deposits = it.first }, { withdrawals = it.second }) }

    val numeric = amount.toDoubleOrNull() ?: 0.0
    val fee = kotlin.math.round(numeric * 10.0) / 100.0
    val total = numeric + fee

    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text("MY WALLET", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211900)), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text("AVAILABLE BALANCE", color = Muted, fontSize = 11.sp)
                Text(balance, color = Gold, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
                Text("Live balance from your ESPORTIX wallet", color = Muted, fontSize = 10.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("DEPOSIT", "WITHDRAW", "HISTORY").forEach { item ->
                Button(onClick = { tab = item; note = "" }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (tab == item) Gold else Panel, contentColor = if (tab == item) Color.Black else Color.White)) { Text(item, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (tab == "DEPOSIT") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("ADD MONEY", color = Gold, fontWeight = FontWeight.Black)
                            OutlinedTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' } }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Amount (minimum ₹10)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                            Text("Wallet credit: ₹${"%.2f".format(numeric)}  ·  10% fee: ₹${"%.2f".format(fee)}  ·  Total pay: ₹${"%.2f".format(total)}", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                            Text("UPI ID", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 16.dp))
                            Text("elightffarena@ptaxis", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            OutlinedButton(onClick = { val clip = android.content.ClipData.newPlainText("ESPORTIX UPI", "elightffarena@ptaxis"); (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip); note = "UPI ID copied." }, modifier = Modifier.fillMaxWidth()) { Text("COPY UPI ID") }
                            Text("UPI app mein manually payment karo. App automatically UPI open nahi karega. Exact total amount pay karo.", color = Muted, fontSize = 11.sp)
                            OutlinedTextField(utr, { utr = it }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("12-digit UTR / transaction reference") }, singleLine = true)
                            OutlinedButton(onClick = { screenshotPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(if (proofUri == null) "ADD PAYMENT SCREENSHOT (OPTIONAL)" else "SCREENSHOT SELECTED") }
                            Button(onClick = {
                                scope.launch {
                                    if (numeric < 10 || utr.trim().isBlank()) { note = "Minimum ₹10 aur UTR required hai."; return@launch }
                                    busy = true; note = "Submitting deposit request..."
                                    try {
                                        val body = JSONObject().put("user_id", userId).put("amount", numeric)
                                            .put("fee_amount", fee).put("paid_amount", total)
                                            .put("transaction_id", utr.trim()).put("utr", utr.trim()).put("status", "pending")
                                        val response = Backend.request("/rest/v1/deposits?select=id", token, "POST", body, "return=representation")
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
                                        utr = ""; amount = ""; proofUri = null
                                        loadWalletHistory(token, userId, { deposits = it.first }, { withdrawals = it.second })
                                    } catch (e: Exception) { note = e.message ?: "Deposit request failed." }
                                    finally { busy = false; onRefresh() }
                                }
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text(if (busy) "PLEASE WAIT..." else "SUBMIT DEPOSIT REQUEST", fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }
        } else if (tab == "WITHDRAW") {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("WITHDRAW MONEY", color = Gold, fontWeight = FontWeight.Black)
                            OutlinedTextField(amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' } }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Amount (minimum ₹50)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                            Text("4% fee: ₹${"%.2f".format(numeric*0.04)} · You receive: ₹${"%.2f".format(numeric-numeric*0.04)}", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                            OutlinedTextField(upi, { upi = it }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("Your UPI ID") }, singleLine = true)
                            Button(onClick = {
                                scope.launch {
                                    if (numeric < 50 || upi.trim().isBlank()) { note = "Minimum withdrawal ₹50 aur UPI ID required hai."; return@launch }
                                    busy = true
                                    try {
                                        val result = JSONObject(Backend.rpc("create_withdrawal_request", token, JSONObject().put("p_amount", numeric).put("p_upi_id", upi.trim())))
                                        note = "Withdrawal request submitted. Amount wallet se reserve hua. Payout: ₹${result.optString("payout_amount", "—")}."
                                        amount = ""; upi = ""
                                        onRefresh()
                                        loadWalletHistory(token, userId, { deposits = it.first }, { withdrawals = it.second })
                                    } catch (e: Exception) { note = e.message ?: "Withdrawal request failed." }
                                    finally { busy = false }
                                }
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text(if (busy) "PROCESSING..." else "REQUEST WITHDRAWAL") }
                        }
                    }
                }
            }
        } else {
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
                            Text("Fee ₹${row.optString("fee_amount", "0")} · Paid ₹${row.optString("paid_amount", row.optString("amount", "0"))}", color = Muted, fontSize = 11.sp)
                            Text("UTR: ${row.optString("utr", row.optString("transaction_id", "—"))}", color = Muted, fontSize = 11.sp)
                            Text(row.optString("rejection_reason", ""), color = Color(0xFFFF7777), fontSize = 11.sp)
                            if (!row.isNull("payment_proof_path")) {
                                Button(onClick = { scope.launch { try { val url = Backend.signedUrl("deposit-proofs", row.optString("payment_proof_path"), token); context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { note = e.message ?: "Could not open proof." } } }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF174B39))) { Text("VIEW PAYMENT PROOF") }
                            }
                        }
                    }
                }
                item { Text("WITHDRAWAL HISTORY", color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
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
                            if (row.optString("status") == "approved" && !row.isNull("created_at") && System.currentTimeMillis() - runCatching { java.time.Instant.parse(row.optString("created_at")).toEpochMilli() }.getOrDefault(0L) >= 3L*24*60*60*1000 && row.isNull("user_bank_statement_path")) {
                                OutlinedButton(onClick = { statementFor = row.optString("id"); pdfPicker.launch("application/pdf") }, modifier = Modifier.fillMaxWidth()) { Text("UPLOAD BANK STATEMENT PDF (IF NOT RECEIVED)") }
                            }
                            if (!row.isNull("payment_proof_path")) {
                                TextButton(onClick = { scope.launch { try { val url = Backend.signedUrl("withdrawal-proofs", row.optString("payment_proof_path"), token); context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { note = e.message ?: "Could not open proof." } } }) { Text("VIEW PAYMENT PROOF", color = Gold) }
                            }
                        }
                    }
                }
            }
        }
        if (note.isNotBlank()) Text(note, color = Gold, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

private suspend fun loadWalletHistory(token: String, userId: String, update: (Pair<List<JSONObject>, List<JSONObject>>) -> Unit) {
    val deps = Backend.loadRows("/rest/v1/deposits?select=*&user_id=eq.$userId&order=created_at.desc&limit=100", token)
    val wds = Backend.loadRows("/rest/v1/withdrawals?select=*&user_id=eq.$userId&order=created_at.desc&limit=100", token)
    update((0 until deps.length()).map { deps.getJSONObject(it) } to (0 until wds.length()).map { wds.getJSONObject(it) })
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LeaderboardScreen(rows: List<JSONObject>) {
    val totals = rows.groupBy { it.optString("user_id", it.optString("player_uid")) }
        .map { (_, values) -> values.first() to values.sumOf { it.optDouble("amount", 0.0) } }
        .sortedByDescending { it.second }.take(100)
    Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp)) {
        Text("TOP EARNERS", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            items(totals) { item ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("🏆", fontSize = 20.sp)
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
private fun androidx.compose.foundation.layout.ColumnScope.ProfileScreen(email: String, name: String, uid: String, onName: (String) -> Unit, onUid: (String) -> Unit, onSave: () -> Unit, onMyMatches: () -> Unit, onNotifications: () -> Unit, onLogout: () -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MY PROFILE", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp)) {
                Text("EMAIL", color = Muted, fontSize = 10.sp)
                Text(email, color = Color.White, modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
                Text("FREE FIRE NAME", color = Muted, fontSize = 10.sp)
                OutlinedTextField(name, onName, Modifier.fillMaxWidth(), label = { Text("Free Fire name") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                Text("FREE FIRE UID", color = Muted, fontSize = 10.sp)
                OutlinedTextField(uid, onUid, Modifier.fillMaxWidth(), label = { Text("6–15 digit UID") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Button(onClick = onSave, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold)) { Text("SAVE FREE FIRE DETAILS", color = Color.Black) }
            }
        }
        OutlinedButton(onClick = onMyMatches, modifier = Modifier.fillMaxWidth()) { Text("MY TOURNAMENTS", color = Gold) }
        OutlinedButton(onClick = onNotifications, modifier = Modifier.fillMaxWidth()) { Text("NOTIFICATION INBOX & SETTINGS", color = Gold) }
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text("LOG OUT", color = Color.White) }
    }
}

@Composable
private fun NativeBottomNav(current: String, onPage: (String) -> Unit) {
    val pages = listOf("HOME" to "⌂", "MATCHES" to "⚔", "TOP" to "♛", "WALLET" to "₹", "PROFILE" to "●")
    Row(Modifier.fillMaxWidth().background(Panel).navigationBarsPadding().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        pages.forEach { (id, glyph) ->
            Column(Modifier.weight(1f).clickable { onPage(id) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(glyph, color = if (current == id) Gold else Muted, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(id, color = if (current == id) Gold else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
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
