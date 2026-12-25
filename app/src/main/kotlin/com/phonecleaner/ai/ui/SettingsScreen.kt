package com.phonecleaner.ai.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
            BodyText(stringResource(R.string.settings_api_key_info))
            BodyText(stringResource(if (hasKey) R.string.settings_key_saved else R.string.settings_key_missing))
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
            BodyText(stringResource(R.string.settings_learned_info))
            learned.forEach { SmallText("• $it", Modifier.padding(top = 4.dp)) }
            Buttons { SideButton(stringResource(R.string.settings_learned_clear), { vm.forgetLearned() }, enabled = learned.isNotEmpty()) }
        }
        Section(stringResource(R.string.settings_dns)) {
            BodyText(stringResource(R.string.settings_dns_info))
            Field(dnsInput, { dnsInput = it }, null, Modifier.padding(top = 10.dp))
            Buttons { SideButton(stringResource(R.string.save), { vm.setDnsHost(dnsInput) }) }
        }
        Section(stringResource(R.string.settings_cache)) {
            BodyText(stringResource(R.string.settings_cache_info))
            Buttons { SideButton(stringResource(R.string.settings_cache_clear), { vm.clearAnalysisCache() }) }
        }
        Section(stringResource(R.string.settings_budget)) {
            BodyText(stringResource(R.string.settings_budget_info))
            Choices(listOf(1f, 2f, 5f, 10f).map { "$" + it.toInt() to it }, budget) { vm.setBudget(it) }
        }
        BodyText(stringResource(R.string.settings_language_info), Modifier.padding(top = 24.dp))
        if (Build.VERSION.SDK_INT >= 33) {
            val ctx = LocalContext.current
            Buttons {
                SideButton(stringResource(R.string.settings_language_button), {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
                })
            }
        }
    }
}

@Composable
private fun ModelCard(title: String, info: String, chosen: ClaudeModel, onChoose: (ClaudeModel) -> Unit) {
    Section(title) {
        BodyText(info)
        ClaudeModel.entries.forEach { m ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = m == chosen, role = Role.RadioButton, onClick = { onChoose(m) }).heightIn(min = Measure.row),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = m == chosen, onClick = null, modifier = Modifier.padding(end = 14.dp))
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(m.title, style = MaterialTheme.typography.titleMedium)
                    SmallText(String.format(Locale.US, "$%.2f / $%.2f per 1M tokens", m.inPrice, m.outPrice))
                }
            }
        }
    }
}
