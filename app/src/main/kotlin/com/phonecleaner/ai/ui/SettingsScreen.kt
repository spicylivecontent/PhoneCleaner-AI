package com.phonecleaner.ai.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.ai.ClaudeModel
import java.util.Locale

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val dns by vm.dnsHost.collectAsStateWithLifecycle()
    val controlModel by vm.controlModel.collectAsStateWithLifecycle()
    val learned by vm.learned.collectAsStateWithLifecycle()
    val budget by vm.budget.collectAsStateWithLifecycle()
    val keyTest by vm.keyTest.collectAsStateWithLifecycle()
    var keyInput by remember { mutableStateOf("") }
    var dnsInput by remember(dns) { mutableStateOf(dns) }

    Page {
        Section(stringResource(R.string.settings_api_key)) {
            BodyText(stringResource(R.string.settings_api_key_info), color = look.muted)
            if (hasKey) DoneText(stringResource(R.string.settings_key_saved)) else WarningText(stringResource(R.string.settings_key_missing))
            Field(
                keyInput, { keyInput = it }, "sk-ant-…", Modifier.padding(top = 10.dp),
                hide = PasswordVisualTransformation(), keyboard = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Buttons {
                MainButton(stringResource(R.string.save), { vm.saveApiKey(keyInput); keyInput = "" }, enabled = keyInput.isNotBlank())
                if (hasKey) {
                    SideButton(stringResource(R.string.settings_test_key), { vm.testApiKey() })
                    SideButton(stringResource(R.string.delete), { vm.saveApiKey("") })
                }
            }
            keyTest?.let {
                BodyText(
                    if (it == MainViewModel.KEY_UNREADABLE) stringResource(R.string.key_unreadable)
                    else stringResource(R.string.settings_test_result, it)
                )
            }
        }
        ModelCard(stringResource(R.string.settings_model), stringResource(R.string.settings_model_info), model) { vm.setModel(it) }
        ModelCard(stringResource(R.string.settings_control_model), stringResource(R.string.settings_control_model_info), controlModel) { vm.setControlModel(it) }
        Section(stringResource(R.string.settings_learned)) {
            BodyText(stringResource(R.string.settings_learned_info), color = look.muted)
            learned.forEach { SmallText("• $it", Modifier.padding(top = 4.dp)) }
            Buttons { SideButton(stringResource(R.string.settings_learned_clear), { vm.forgetLearned() }, enabled = learned.isNotEmpty()) }
        }
        Section(stringResource(R.string.settings_dns)) {
            BodyText(stringResource(R.string.settings_dns_info), color = look.muted)
            Field(dnsInput, { dnsInput = it }, null, Modifier.padding(top = 10.dp))
            Buttons { SideButton(stringResource(R.string.save), { vm.setDnsHost(dnsInput) }) }
        }
        Section(stringResource(R.string.settings_cache)) {
            BodyText(stringResource(R.string.settings_cache_info), color = look.muted)
            Buttons { SideButton(stringResource(R.string.settings_cache_clear), { vm.clearAnalysisCache() }) }
        }
        Section(stringResource(R.string.settings_budget)) {
            BodyText(stringResource(R.string.settings_budget_info), color = look.muted)
            Choices(listOf(1f, 2f, 5f, 10f).map { "$" + it.toInt() to it }, budget) { vm.setBudget(it) }
        }
        Section(stringResource(R.string.settings_language)) {
            BodyText(stringResource(R.string.settings_language_info))
            if (Build.VERSION.SDK_INT >= 33) {
                val ctx = LocalContext.current
                Buttons {
                    SideButton(stringResource(R.string.settings_language_button), {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
                    }, symbol = Symbol.LANGUAGE)
                }
            }
        }
    }
}

@Composable
private fun ModelCard(title: String, info: String, chosen: ClaudeModel, onChoose: (ClaudeModel) -> Unit) {
    Section(title) {
        BodyText(info, color = look.muted)
        ClaudeModel.entries.forEach { m -> ChoiceRow(m.title, String.format(Locale.US, "$%.2f / $%.2f per 1M tokens", m.inPrice, m.outPrice), m == chosen) { onChoose(m) } }
    }
}
