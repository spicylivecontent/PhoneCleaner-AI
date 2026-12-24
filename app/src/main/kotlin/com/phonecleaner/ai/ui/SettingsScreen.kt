package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionCard(stringResource(R.string.settings_api_key)) {
            BodyText(stringResource(R.string.settings_api_key_info))
            BodyText(stringResource(if (hasKey) R.string.settings_key_saved else R.string.settings_key_missing))
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text("sk-ant-…") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.saveApiKey(keyInput); keyInput = "" }, enabled = keyInput.isNotBlank()) {
                    Text(stringResource(R.string.save))
                }
                if (hasKey) {
                    OutlinedButton(onClick = { vm.testApiKey() }) { Text(stringResource(R.string.settings_test_key)) }
                    OutlinedButton(onClick = { vm.saveApiKey("") }) { Text(stringResource(R.string.delete)) }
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
        SectionCard(stringResource(R.string.settings_learned)) {
            BodyText(stringResource(R.string.settings_learned_info))
            learned.forEach { Text("• $it", Modifier.padding(top = 4.dp), style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = { vm.forgetLearned() }, enabled = learned.isNotEmpty(), modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.settings_learned_clear))
            }
        }
        SectionCard(stringResource(R.string.settings_dns)) {
            BodyText(stringResource(R.string.settings_dns_info))
            OutlinedTextField(
                value = dnsInput,
                onValueChange = { dnsInput = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Button(onClick = { vm.setDnsHost(dnsInput) }, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.save))
            }
        }
        SectionCard(stringResource(R.string.settings_cache)) {
            BodyText(stringResource(R.string.settings_cache_info))
            OutlinedButton(onClick = { vm.clearAnalysisCache() }, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.settings_cache_clear))
            }
        }
        SectionCard(stringResource(R.string.settings_budget)) {
            BodyText(stringResource(R.string.settings_budget_info))
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1f, 2f, 5f, 10f).forEach { v ->
                    val label = "$" + v.toInt()
                    if (v == budget) Button(onClick = {}) { Text(label) }
                    else OutlinedButton(onClick = { vm.setBudget(v) }) { Text(label) }
                }
            }
        }
        BodyText(stringResource(R.string.settings_language_info))
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            OutlinedButton(onClick = {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))
                    )
                }
            }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.settings_language_button)) }
        }
    }
}

@Composable
private fun ModelCard(title: String, info: String, chosen: ClaudeModel, onChoose: (ClaudeModel) -> Unit) {
    SectionCard(title) {
        BodyText(info)
        ClaudeModel.entries.forEach { m ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = m == chosen, onClick = { onChoose(m) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = m == chosen, onClick = { onChoose(m) })
                Column {
                    Text(m.title)
                    Text(
                        String.format(Locale.US, "$%.2f / $%.2f per 1M tokens", m.inPrice, m.outPrice),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
