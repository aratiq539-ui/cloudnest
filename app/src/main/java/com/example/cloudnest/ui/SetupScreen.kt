package com.example.cloudnest.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R
import com.example.cloudnest.SetupState
import com.example.cloudnest.net.UserAuth

@Composable
fun SetupScreen(vm: MainViewModel) {
    val state by vm.setup.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val userMode = prefs.mode == "user"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            HeroOrb()
            Text(
                stringResource(R.string.setup_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp),
            )
            Text(
                stringResource(R.string.setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ModeCard(Icons.Filled.SmartToy, R.string.mode_bot, R.string.mode_bot_sub, selected = !userMode) {
                vm.chooseAccountMode(false)
            }
            ModeCard(Icons.Filled.Person, R.string.mode_account, R.string.mode_account_sub, selected = userMode) {
                vm.chooseAccountMode(true)
            }
        }

        AnimatedContent(
            targetState = userMode,
            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
            label = "mode",
        ) { user ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (user) AccountLogin(vm, state) else BotSetup(vm, state)
            }
        }

        Text(
            stringResource(R.string.about_version, vm.versionName),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A glowing cloud with two soft rings that keep expanding. */
@Composable
private fun HeroOrb() {
    val transition = rememberInfiniteTransition(label = "orb")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.7f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "orbScale",
    )
    val ring by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "orbAlpha",
    )
    val primary = MaterialTheme.colorScheme.primary
    Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(84.dp)
                .scale(scale)
                .alpha(ring)
                .background(primary, CircleShape)
        )
        Box(
            Modifier
                .size(88.dp)
                .background(Brush.linearGradient(listOf(primary, LocalAccentSecond.current)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Cloud, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
        }
    }
}

@Composable
private fun RowScope.ModeCard(
    icon: ImageVector,
    title: Int,
    subtitle: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val border by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        tween(250),
        label = "modeBorder",
    )
    val background by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surfaceContainer,
        tween(250),
        label = "modeBackground",
    )
    Surface(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = background,
        border = BorderStroke(if (selected) 2.dp else 1.dp, border),
    ) {
        Column(Modifier.padding(14.dp)) {
            IconBadge(icon, MaterialTheme.colorScheme.primary, size = 36.dp)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BotSetup(vm: MainViewModel, state: SetupState) {
    var token by rememberSaveable { mutableStateOf("") }
    var chatId by rememberSaveable { mutableStateOf("") }

    Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyMedium)
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.setup_step1), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.setup_step2), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.setup_step3), style = MaterialTheme.typography.bodySmall)
        }
    }
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        singleLine = true,
        label = { Text(stringResource(R.string.field_token)) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = chatId,
        onValueChange = { chatId = it },
        singleLine = true,
        label = { Text(stringResource(R.string.field_chat_id)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        onClick = { vm.detectChats(token) },
        enabled = token.isNotBlank() && !state.loading,
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp),
    ) {
        Text(stringResource(R.string.btn_detect))
    }
    state.chats.forEach { chat ->
        TextButton(onClick = { chatId = chat.id }, modifier = Modifier.fillMaxWidth()) {
            Text("${chat.title}  (${chat.id})")
        }
    }
    ErrorLine(state)
    Button(
        onClick = { vm.connect(token, chatId) },
        enabled = token.isNotBlank() && chatId.isNotBlank() && !state.loading,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        ButtonLabel(state.loading, R.string.btn_connect)
    }
}

private fun stepOf(auth: UserAuth): Int = when (auth) {
    UserAuth.Unavailable -> -1
    UserAuth.Idle, UserAuth.Starting, is UserAuth.Failed -> 0
    UserAuth.WaitPhone -> 1
    is UserAuth.WaitCode -> 2
    is UserAuth.WaitPassword -> 3
    UserAuth.Ready -> 4
}

@Composable
private fun StepDots(current: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(4) { index ->
            val width by animateDpAsState(if (index == current) 36.dp else 18.dp, tween(300), label = "stepWidth")
            val color by animateColorAsState(
                if (index <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                tween(300),
                label = "stepColor",
            )
            Box(
                Modifier
                    .width(width)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
private fun AccountLogin(vm: MainViewModel, state: SetupState) {
    val auth by vm.userAuth.collectAsStateWithLifecycle()
    var apiId by rememberSaveable { mutableStateOf("") }
    var apiHash by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    Text(stringResource(R.string.account_intro), style = MaterialTheme.typography.bodyMedium)
    if (stepOf(auth) >= 0) StepDots(stepOf(auth))

    AnimatedContent(
        targetState = auth,
        contentKey = { stepOf(it) },
        transitionSpec = {
            (fadeIn(tween(250)) + slideInHorizontally(tween(250)) { it / 6 }) togetherWith
                (fadeOut(tween(150)) + slideOutHorizontally(tween(150)) { -it / 6 })
        },
        label = "accountStep",
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (current) {
                UserAuth.Unavailable -> {
                    Text(
                        stringResource(R.string.account_need_lib),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    val problem = vm.userProblem
                    if (problem.isNotBlank()) {
                        Text(
                            stringResource(R.string.account_problem, problem),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                UserAuth.WaitPhone -> {
                    Text(stringResource(R.string.account_phone_help), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.field_phone)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ErrorLine(state)
                    Button(
                        onClick = { vm.submitPhone(phone) },
                        enabled = phone.isNotBlank() && !state.loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) { ButtonLabel(state.loading, R.string.btn_send_code) }
                }

                is UserAuth.WaitCode -> {
                    Text(stringResource(R.string.account_code_sent, current.phone), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(8) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 24.sp, letterSpacing = 8.sp, textAlign = TextAlign.Center),
                        label = { Text(stringResource(R.string.field_code)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ErrorLine(state)
                    Button(
                        onClick = { vm.submitCode(code) },
                        enabled = code.length >= 4 && !state.loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) { ButtonLabel(state.loading, R.string.btn_confirm) }
                }

                is UserAuth.WaitPassword -> {
                    Text(
                        stringResource(R.string.account_password_help) +
                            if (current.hint.isNotBlank()) " (${current.hint})" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.field_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ErrorLine(state)
                    Button(
                        onClick = { vm.submitPassword(password) },
                        enabled = password.isNotBlank() && !state.loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) { ButtonLabel(state.loading, R.string.btn_confirm) }
                }

                UserAuth.Starting, UserAuth.Ready -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.account_connecting))
                    }
                }

                UserAuth.Idle, is UserAuth.Failed -> {
                    Text(stringResource(R.string.account_api_help), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = apiId,
                        onValueChange = { apiId = it.filter { ch -> ch.isDigit() } },
                        singleLine = true,
                        label = { Text(stringResource(R.string.field_api_id)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = apiHash,
                        onValueChange = { apiHash = it.trim() },
                        singleLine = true,
                        label = { Text(stringResource(R.string.field_api_hash)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (current is UserAuth.Failed && current.message.isNotBlank()) {
                        Text(current.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    ErrorLine(state)
                    Button(
                        onClick = { vm.startUserLogin(apiId, apiHash) },
                        enabled = apiId.isNotBlank() && apiHash.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) { Text(stringResource(R.string.btn_continue)) }
                }
            }
        }
    }
    Text(
        stringResource(R.string.account_warning),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorLine(state: SetupState) {
    state.error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ButtonLabel(loading: Boolean, label: Int) {
    if (loading) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
    } else {
        Text(stringResource(label))
    }
}
