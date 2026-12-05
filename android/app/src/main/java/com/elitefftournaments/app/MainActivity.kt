package com.elitefftournaments.app

import android.os.Bundle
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

    suspend fun saveProfile(token: String, userId: String, name: String, uid: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("ff_name", name).put("ff_uid", uid)
        request("/rest/v1/profiles?id=eq.$userId", token, "PATCH", body, "return=minimal")
    }
}

@Composable
private fun EsporTixApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("esportix_native_session", android.content.Context.MODE_PRIVATE) }
    var token by remember { mutableStateOf(prefs.getString("access_token", null)) }
    var userId by remember { mutableStateOf(prefs.getString("user_id", null).orEmpty()) }
    var email by remember { mutableStateOf(prefs.getString("email", null).orEmpty()) }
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
                                    token = access
                                    userId = user.optString("id")
                                    email = user.optString("email", emailInput.trim())
                                    prefs.edit().putString("access_token", token).putString("user_id", userId).putString("email", email).apply()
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
                        "MATCHES" -> MatchesScreen(tournaments, busy, onRefresh = { loadAppData(token!!, userId) })
                        "WALLET" -> WalletScreen(wallet, message)
                        "TOP" -> LeaderboardScreen(leaderboard)
                        else -> ProfileScreen(email, ffName, ffUid, onName = { ffName = it }, onUid = { ffUid = it }, onSave = {
                            scope.launch {
                                busy = true
                                try { Backend.saveProfile(token!!, userId, ffName.trim(), ffUid.trim()); message = "Free Fire details saved." }
                                catch (e: Exception) { message = e.message ?: "Save failed" }
                                finally { busy = false }
                            }
                        }, onLogout = {
                            prefs.edit().clear().apply(); token = null; userId = ""; email = ""; page = "HOME"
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
                TextButton(onClick = { onMode("LOGIN") }, modifier = Modifier.fillMaxWidth()) { Text("Forgot password? Use website reset link", color = Muted, fontSize = 11.sp) }
            }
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
private fun androidx.compose.foundation.layout.ColumnScope.MatchesScreen(matches: List<JSONObject>, busy: Boolean, onRefresh: () -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MATCHES", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("REFRESH", color = Gold) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        if (matches.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No tournaments available right now.", color = Muted) }
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(matches) { match ->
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
                        Text("Registration and secure slot payment will be enabled in the next native module.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.WalletScreen(balance: String, message: String) {
    Column(Modifier.fillMaxWidth().weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("MY WALLET", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Text("AVAILABLE BALANCE", color = Muted, fontSize = 11.sp)
                Text(balance, color = Gold, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Text("DEPOSIT & WITHDRAW", color = Gold, fontWeight = FontWeight.Bold)
        Text("Native payment forms and transaction history are being connected to the existing verified wallet RPCs. No payment will be simulated or deducted in this build.", color = Muted, fontSize = 13.sp)
        if (message.isNotBlank()) Text(message, color = Gold, fontSize = 12.sp)
    }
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
private fun androidx.compose.foundation.layout.ColumnScope.ProfileScreen(email: String, name: String, uid: String, onName: (String) -> Unit, onUid: (String) -> Unit, onSave: () -> Unit, onLogout: () -> Unit) {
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
