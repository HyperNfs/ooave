package io.github.artcraftandroid.capcraft.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ai.providers.ProviderConnectionTester
import io.github.artcraftandroid.capcraft.ai.providers.connectionError
import io.github.artcraftandroid.capcraft.settings.AiProviderConfig
import io.github.artcraftandroid.capcraft.settings.AiProviderRepository
import io.github.artcraftandroid.capcraft.settings.AiProviderSettings
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import kotlinx.coroutines.launch

/** Global AI provider configuration. Uses the app's existing dark settings palette. */
@Composable
fun AiProvidersScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repo = remember { AiProviderRepository(context) }
    val providers = remember { mutableStateListOf<AiProviderConfig>().also { it.addAll(repo.list()) } }
    var activeId by remember { mutableStateOf(repo.active()?.id.orEmpty()) }
    var testing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun persist() {
        repo.save(providers)
        repo.setActive(activeId)
    }

    fun update(index: Int, change: (AiProviderConfig) -> AiProviderConfig) {
        providers[index] = change(providers[index])
        persist()
    }

    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("AI & Providers", style = Type.BodyStrong)
        Spacer(Modifier.height(8.dp))
        Text("The AI panel uses the active provider. Keys are stored encrypted on this device.", style = Type.Small)
        Spacer(Modifier.height(12.dp))
        providers.forEachIndexed { index, provider ->
            ProviderCard(
                provider = provider,
                active = provider.id == activeId,
                onActivate = { activeId = provider.id; persist() },
                onName = { value -> update(index) { p -> p.copy(name = value) } },
                onEndpoint = { update(index) { p -> p.copy(endpoint = it) } },
                onModel = { update(index) { p -> p.copy(model = it) } },
                onKey = { update(index) { p -> p.copy(apiKey = it) } },
                onDelete = if (providers.size > 1) {
                    { repo.remove(provider.id); providers.removeAt(index); if (activeId == provider.id) activeId = providers.firstOrNull()?.id.orEmpty() }
                } else null,
                onTest = {
                    testing = true; status = null
                    scope.launch {
                        val result = ProviderConnectionTester.test(providers[index])
                        status = result.getOrNull()?.let { "Connected" } ?: connectionError(result.exceptionOrNull() ?: Throwable())
                        testing = false
                    }
                },
                testing = testing,
            )
            Spacer(Modifier.height(12.dp))
        }
        status?.let { Text(it, style = Type.Small); Spacer(Modifier.height(8.dp)) }
        Row {
            listOf(AiProviderSettings.PRESET_OPENROUTER, AiProviderSettings.PRESET_OPENAI, AiProviderSettings.PRESET_CUSTOM).forEach { preset ->
                Box(Modifier.padding(end = 8.dp).height(38.dp).clickable {
                    val p = AiProviderSettings.newProvider(preset)
                    providers.add(p); activeId = p.id; persist()
                }, contentAlignment = Alignment.Center) {
                    Text("+ ${label(preset)}", style = Type.Small, color = Palette.Accent)
                }
            }
        }
    }
}

private fun label(preset: String) = when (preset) {
    AiProviderSettings.PRESET_OPENROUTER -> "OpenRouter"
    AiProviderSettings.PRESET_OPENAI -> "OpenAI"
    else -> "Custom"
}

@Composable
private fun ProviderCard(
    provider: AiProviderConfig,
    active: Boolean,
    onActivate: () -> Unit,
    onName: (String) -> Unit,
    onEndpoint: (String) -> Unit,
    onModel: (String) -> Unit,
    onKey: (String) -> Unit,
    onDelete: (() -> Unit)?,
    onTest: () -> Unit,
    testing: Boolean,
) {
    var keyInput by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().background(Palette.Card, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(provider.name, style = Type.BodyStrong, modifier = Modifier.weight(1f))
            if (!active) Text("Use", style = Type.Small, color = Palette.Accent, modifier = Modifier.clickable(onClick = onActivate).padding(8.dp))
            else Text("Active", style = Type.Small, color = Palette.Accent)
        }
        Spacer(Modifier.height(8.dp))
        Field("Name", provider.name, onName)
        Field("Endpoint", provider.endpoint, onEndpoint)
        Field("Model", provider.model, onModel)
        Field(if (provider.apiKey.isBlank()) "API key" else "API key (saved - type to replace)", keyInput,
            { keyInput = it; onKey(it) }, secret = true)
        Spacer(Modifier.height(8.dp))
        Row {
            Text(if (testing) "Testing…" else "Test connection", style = Type.Small, color = Palette.Accent,
                modifier = Modifier.clickable(enabled = !testing, onClick = onTest).padding(end = 16.dp, top = 6.dp, bottom = 6.dp))
            onDelete?.let { delete ->
                Text("Remove", style = Type.Small, color = Palette.Danger,
                    modifier = Modifier.clickable(onClick = delete).padding(vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false) {
    Text(label, style = Type.Tiny)
    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).background(Palette.EditorTop, androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart) {
        BasicTextField(value = value, onValueChange = onChange, singleLine = true,
            textStyle = Type.Small.copy(color = Palette.Text),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
    }
    Spacer(Modifier.height(6.dp))
}
