package io.github.sherazi5110.cloudstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.sherazi5110.cloudstream.b2b.B2B
import kotlinx.coroutines.launch

/** B2B GOAT TV: in front of the app until the viewer signs in to the provider's panel, or when the line has ended. */
@Composable
fun B2BGate(content: @Composable () -> Unit) {
    if (!B2B.enabled) return content()
    val stop = B2B.stopped
    when {
        !B2B.signedIn -> B2BSignIn()
        stop != null -> B2BStopped(stop)
        else -> content()
    }
}

@Composable
private fun B2BBackdrop(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        GlassBackdrop(Modifier.fillMaxSize())
        content()
    }
}

@Composable
private fun B2BSignIn() {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(B2B.signedOutMessage) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun go() {
        if (busy) return
        if (user.isBlank() || pass.isBlank()) { error = "Enter your username and password."; return }
        busy = true; error = null
        scope.launch {
            error = B2B.login(user, pass)
            busy = false
        }
    }
    B2BBackdrop {
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp)
            .background(Palette.pane(0.78f), RoundedCornerShape(24.dp)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Logo(84.dp)
            Text("B2B GOAT TV", style = MaterialTheme.typography.headlineSmall)
            Text("Sign in with the username and password from your provider.", style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, color = Palette.muted)
            OutlinedTextField(user, { user = it }, singleLine = true, label = { Text("Username") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth().focusRequester(first).tvKeyboard())
            OutlinedTextField(pass, { pass = it }, singleLine = true, label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().tvKeyboard())
            error?.let { Text(it, color = Color(0xFFFF8A8A), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            if (busy) Spinner(Modifier.size(40.dp))
            else PillButton("Sign in", Icons.AutoMirrored.Filled.Login, Modifier.fillMaxWidth()) { go() }
        }
    }
}

@Composable
private fun B2BStopped(stop: B2B.Stop) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    B2BBackdrop {
        Column(Modifier.widthIn(max = 480.dp).padding(28.dp).background(Palette.pane(0.78f), RoundedCornerShape(24.dp)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Logo(72.dp)
            Text(stop.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(stop.message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = Palette.text.copy(alpha = 0.8f))
            stop.support?.let { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = Palette.accent) }
            if (busy) Spinner(Modifier.size(40.dp))
            else PillButton("Check again", Icons.Filled.Refresh) { busy = true; scope.launch { B2B.check(); busy = false } }
            PillButton("Sign in with another account", null, primary = false, compact = true) { B2B.signOut() }
        }
    }
}
