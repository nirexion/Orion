package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.mcp.LocalWorkflowStepResult
import com.example.ui.GitHubWorkspaceState
import com.example.ui.theme.OrionGlassBorder
import com.example.ui.theme.OrionPrimaryCyan
import com.example.ui.theme.OrionSecondaryBackground
import com.example.ui.theme.OrionSecondaryViolet
import com.example.ui.theme.OrionStatusVerified
import com.example.ui.theme.OrionStatusWarning
import com.example.ui.theme.OrionTextPrimary
import com.example.ui.theme.OrionTextSecondary
import org.json.JSONObject

/**
 * Unified AI ↔ Local Android Device Workflow & Direct Browser / GitHub App Coding Bridge.
 * No option-selection menus and no MCP servers: executes local Android device workflows directly
 * in the presence of ChatGPT, Gemini, and Claude.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MobileOsControlDeck(
    activeModelId: String,
    activeModelDisplayName: String,
    autonomousModeEnabled: Boolean,
    autoClipboardBridgeEnabled: Boolean = true,
    lastBridgeExecutionLog: String = "",
    githubWorkspace: GitHubWorkspaceState = GitHubWorkspaceState(),
    localWorkflowSteps: List<LocalWorkflowStepResult> = emptyList(),
    browserCodingUrl: String = "https://github.dev/google/artemis",
    onSelectModel: (String) -> Unit,
    onToggleAutonomousMode: (Boolean) -> Unit,
    onToggleAutoClipboardBridge: (Boolean) -> Unit = {},
    onExecuteMobileCommand: (String) -> Unit,
    onLaunchOfficialProviderWithOverlay: (String) -> Unit = {},
    onRunClipboardAiCommand: () -> Unit = {},
    onUpdateGitHubFields: (String?, String?, String?, String?, String?, String?) -> Unit = { _, _, _, _, _, _ -> },
    onFetchGitHubFile: () -> Unit = {},
    onCommitGitHubFile: () -> Unit = {},
    onOpenInGitHubAppOrWebIde: (Boolean) -> Unit = {},
    onAiGenerateCodeIntoBuffer: (String) -> Unit = {},
    onUpdateBrowserUrl: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var workflowDirectiveInput by remember { mutableStateOf("") }
    var browserUrlInput by remember(browserCodingUrl) { mutableStateOf(browserCodingUrl) }
    var activeWebViewRef by remember { mutableStateOf<WebView?>(null) }

    val aiPresenceModels = listOf(
        Triple("gpt-4o", "ChatGPT-4o", "OpenAI"),
        Triple("gemini-4-hydrogen", "Gemini 4", "Google"),
        Triple("claude-3-5-sonnet-latest", "Claude 3.5", "Anthropic")
    )

    OrionGlassPanel(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
    ) {
        // 1. Header: Local Android Device Workflow Bridge + AI Presence (ChatGPT, Gemini, Claude)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI ↔ LOCAL ANDROID DEVICE WORKFLOW BRIDGE",
                    style = MaterialTheme.typography.labelLarge,
                    color = OrionPrimaryCyan
                )
                Text(
                    text = "Active AI Presence: $activeModelDisplayName • Direct Local Device Execution",
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Auto-Run",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (autonomousModeEnabled) OrionStatusVerified else OrionTextSecondary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Switch(
                    checked = autonomousModeEnabled,
                    onCheckedChange = onToggleAutonomousMode,
                    modifier = Modifier.testTag("autonomous_operator_switch")
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Active AI Presence & Official Companion Launchers (ChatGPT, Gemini, Claude, GitHub App)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            aiPresenceModels.forEach { (modelId, shortName, vendor) ->
                val isSelected = activeModelId == modelId
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) OrionPrimaryCyan.copy(alpha = 0.22f) else OrionSecondaryBackground,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) OrionPrimaryCyan else OrionGlassBorder
                    ),
                    modifier = Modifier
                        .testTag("quick_brain_$modelId")
                        .clickable { onSelectModel(modelId) }
                ) {
                    Text(
                        text = "$shortName ($vendor)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) OrionPrimaryCyan else OrionTextPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            listOf(
                Triple("OPENAI", "ChatGPT App + Bridge", OrionStatusVerified),
                Triple("GEMINI", "Gemini App + Bridge", OrionPrimaryCyan),
                Triple("ANTHROPIC", "Claude App + Bridge", OrionSecondaryViolet),
                Triple("GITHUB", "GitHub App + Bridge", OrionStatusWarning)
            ).forEach { (providerId, label, accent) ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accent),
                    modifier = Modifier
                        .testTag("launch_companion_$providerId")
                        .clickable { onLaunchOfficialProviderWithOverlay(providerId) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Launch,
                            contentDescription = label,
                            tint = accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextPrimary
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Direct Local Android Workflow Runner (No Option Menus)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = workflowDirectiveInput,
                onValueChange = { workflowDirectiveInput = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("free_form_bridge_input"),
                label = { Text("Run Local Android Device Workflow with $activeModelDisplayName") },
                placeholder = {
                    Text(
                        text = "e.g. Write Kotlin code and open in GitHub app, or code in browser…",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OrionPrimaryCyan,
                    unfocusedBorderColor = OrionGlassBorder
                )
            )

            Button(
                onClick = {
                    if (workflowDirectiveInput.isNotBlank()) {
                        onAiGenerateCodeIntoBuffer(workflowDirectiveInput)
                        onExecuteMobileCommand(workflowDirectiveInput)
                        workflowDirectiveInput = ""
                    } else {
                        onRunClipboardAiCommand()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrionPrimaryCyan,
                    contentColor = Color(0xFF031421)
                ),
                modifier = Modifier.testTag("execute_free_form_bridge_button")
            ) {
                Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Run Local Workflow")
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 3. Direct GitHub App & Local Android Device Code Editor
        Text(
            text = "DIRECT CODING ON GITHUB APP & LOCAL ANDROID WORKSPACE",
            style = MaterialTheme.typography.labelSmall,
            color = OrionPrimaryCyan
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = githubWorkspace.ownerRepo,
                onValueChange = { onUpdateGitHubFields(it, null, null, null, null, null) },
                label = { Text("GitHub Repo (owner/repo)") },
                modifier = Modifier
                    .weight(1.1f)
                    .testTag("github_repo_input"),
                singleLine = true
            )
            OutlinedTextField(
                value = githubWorkspace.filePath,
                onValueChange = { onUpdateGitHubFields(null, null, it, null, null, null) },
                label = { Text("File Path") },
                modifier = Modifier
                    .weight(0.9f)
                    .testTag("github_filepath_input"),
                singleLine = true
            )
            OutlinedTextField(
                value = githubWorkspace.branch,
                onValueChange = { onUpdateGitHubFields(null, it, null, null, null, null) },
                label = { Text("Branch") },
                modifier = Modifier
                    .weight(0.5f)
                    .testTag("github_branch_input"),
                singleLine = true
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        OutlinedTextField(
            value = githubWorkspace.codeEditorBuffer,
            onValueChange = { onUpdateGitHubFields(null, null, null, null, null, it) },
            label = { Text("Local Android Device Code Buffer (${githubWorkspace.filePath})") },
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .testTag("github_code_editor_buffer"),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = OrionPrimaryCyan,
                unfocusedBorderColor = OrionGlassBorder
            )
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onOpenInGitHubAppOrWebIde(false) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrionStatusWarning,
                    contentColor = Color(0xFF031421)
                ),
                modifier = Modifier.testTag("open_in_github_app_button")
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.Launch, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Write Directly in GitHub App")
            }

            Button(
                onClick = onCommitGitHubFile,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrionStatusVerified,
                    contentColor = Color(0xFF032117)
                ),
                modifier = Modifier.testTag("commit_github_file_button")
            ) {
                Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Commit from Local Device")
            }

            OutlinedButton(
                onClick = onFetchGitHubFile,
                border = BorderStroke(1.dp, OrionPrimaryCyan),
                modifier = Modifier.testTag("fetch_github_file_button")
            ) {
                Icon(imageVector = Icons.Default.Download, contentDescription = null, tint = OrionPrimaryCyan)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Pull from GitHub", color = OrionPrimaryCyan)
            }

            OutlinedButton(
                onClick = { onAiGenerateCodeIntoBuffer("Write complete implementation for ${githubWorkspace.filePath}") },
                border = BorderStroke(1.dp, OrionSecondaryViolet),
                modifier = Modifier.testTag("ai_generate_code_button")
            ) {
                Icon(imageVector = Icons.Default.AutoAwesome, contentDescription = null, tint = OrionSecondaryViolet)
                Spacer(modifier = Modifier.width(4.dp))
                Text("AI Write Code", color = OrionTextPrimary)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 4. Live In-App Browser Coding Canvas (Code Directly in Browser on Local Android Device)
        Text(
            text = "LIVE IN-BROWSER CODING WORKSPACE (ON-DEVICE BROWSER IDE)",
            style = MaterialTheme.typography.labelSmall,
            color = OrionPrimaryCyan
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = browserUrlInput,
                onValueChange = { browserUrlInput = it },
                label = { Text("Browser Coding URL (github.dev / github.com / vscode.dev)") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_coding_url_input"),
                singleLine = true
            )
            Button(
                onClick = {
                    onUpdateBrowserUrl(browserUrlInput)
                    activeWebViewRef?.loadUrl(browserUrlInput)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrionPrimaryCyan,
                    contentColor = Color(0xFF031421)
                ),
                modifier = Modifier.testTag("load_browser_coding_url_button")
            ) {
                Text("Open")
            }
            OutlinedButton(
                onClick = {
                    val escapedCode = JSONObject.quote(githubWorkspace.codeEditorBuffer)
                    val jsScript = """
                        (function() {
                            var active = document.activeElement;
                            if (active && (active.tagName === 'TEXTAREA' || active.tagName === 'INPUT')) {
                                active.value = $escapedCode;
                                active.dispatchEvent(new Event('input', { bubbles: true }));
                                return 'Injected into active editor';
                            }
                            var ta = document.querySelector('textarea');
                            if (ta) {
                                ta.value = $escapedCode;
                                ta.dispatchEvent(new Event('input', { bubbles: true }));
                                return 'Injected into page textarea';
                            }
                            navigator.clipboard && navigator.clipboard.writeText($escapedCode);
                            return 'Staged in browser clipboard';
                        })();
                    """.trimIndent()
                    activeWebViewRef?.evaluateJavascript(jsScript, null)
                    onExecuteMobileCommand("Injected local Android code buffer into live Browser IDE.")
                },
                border = BorderStroke(1.dp, OrionSecondaryViolet),
                modifier = Modifier.testTag("inject_code_into_browser_dom_button")
            ) {
                Icon(imageVector = Icons.Default.Language, contentDescription = null, tint = OrionSecondaryViolet)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Inject Code to Browser", color = OrionTextPrimary)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = OrionSecondaryBackground,
            border = BorderStroke(1.dp, OrionPrimaryCyan.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        webViewClient = WebViewClient()
                        webChromeClient = WebChromeClient()
                        loadUrl(browserCodingUrl)
                        activeWebViewRef = this
                    }
                },
                update = { webView ->
                    activeWebViewRef = webView
                }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 5. Local Android Device Workflow Execution Trace
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrionSecondaryBackground,
            border = BorderStroke(1.dp, OrionStatusVerified.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = "LOCAL ANDROID DEVICE WORKFLOW EXECUTION TRACE",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrionStatusVerified
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = lastBridgeExecutionLog,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrionTextPrimary
                )

                if (localWorkflowSteps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    localWorkflowSteps.forEach { step ->
                        Text(
                            text = "• Step ${step.stepIndex} [${step.status}] ${step.title}: ${step.outputDetail}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OrionTextSecondary,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
