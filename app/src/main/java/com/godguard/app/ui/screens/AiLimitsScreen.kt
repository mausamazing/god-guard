package com.godguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.components.StatusPill
import com.godguard.app.ui.viewmodel.MainViewModel

@Composable
fun AiLimitsScreen(viewModel: MainViewModel) {
    val loading by viewModel.aiLoading.collectAsState()
    val error by viewModel.aiError.collectAsState()
    val recommendation by viewModel.aiRecommendation.collectAsState()

    val hasBuiltIn = viewModel.prefs.hasBuiltInGeminiKey
    var apiKeyOverride by remember { mutableStateOf(viewModel.prefs.geminiApiKey) }
    var model by remember { mutableStateOf(viewModel.prefs.geminiModel) }
    var goal by remember { mutableStateOf(viewModel.prefs.studyGoal) }
    var autoEnabled by remember { mutableStateOf(viewModel.prefs.aiAutoMonitorEnabled) }
    val lastSummary = viewModel.prefs.latestAiSummary
    val canAnalyze = apiKeyOverride.isNotBlank() || hasBuiltIn

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Gemini AI Safe Limits", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Analyzes only aggregated daily app usage minutes (no messages or personal content).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily AI Monitoring", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Enabled by default — runs max once a day so quota is never overused.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoEnabled,
                    onCheckedChange = {
                        autoEnabled = it
                        viewModel.prefs.aiAutoMonitorEnabled = it
                    }
                )
            }
        }

        if (hasBuiltIn) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill("AI Ready (Built-in)", true)
                Text("No key entry needed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (lastSummary.isNotBlank() && recommendation == null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Latest Daily AI Note", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(lastSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        OutlinedTextField(
            value = apiKeyOverride,
            onValueChange = { apiKeyOverride = it },
            label = { Text(if (hasBuiltIn) "Custom API Key (optional override)" else "Gemini API Key") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = goal,
            onValueChange = { goal = it },
            label = { Text("Study Goal") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        Button(
            enabled = !loading && canAnalyze,
            onClick = { viewModel.analyzeWithGemini(apiKeyOverride, model, goal) },
            modifier = Modifier.fillMaxWidth()
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.height(18.dp), strokeWidth = 2.dp)
            } else {
                Text("Analyze with Gemini")
            }
        }

        if (error != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(error!!, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        recommendation?.let { rec ->
            Spacer(Modifier.height(4.dp))
            SectionHeader("AI-Recommended Safe Limits")
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Do you want to follow these standard safe limits?", fontWeight = FontWeight.Bold)
                    Text(rec.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Target total distracting time: ${rec.targetTotalDailyMinutes} min/day", style = MaterialTheme.typography.labelMedium)
                }
            }

            rec.items.forEach { item ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.appLabel, fontWeight = FontWeight.Medium)
                            Text(item.rationale, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${item.recommendedDailyMinutes}m/day", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Button(
                onClick = { viewModel.applyAiLimits(rec.items) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Apply & Lock In Safe Limits")
            }
        }
    }
}
