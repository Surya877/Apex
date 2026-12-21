package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.MarketTime
import com.example.domain.CopilotMessage
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBgElevated
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketCopilotSheet(
    messages: List<CopilotMessage>,
    isStreaming: Boolean,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val quickPrompts = remember {
        listOf(
            "Why is NIFTY 50 moving today?",
            "How do crude oil & USD/INR affect my positions?",
            "Which active signals look strongest?",
            "Summarize today's global risks"
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ApexBgElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = "AI Market Assistant", tint = ApexBlue, modifier = Modifier.size(20.dp))
                    Column {
                        Text("Ask AI Market Assistant", style = MaterialTheme.typography.titleMedium, color = ApexTextPrimary)
                        Text("Grounded in live NSE quotes, macro strip, positions & news", fontSize = 11.sp, color = ApexTextMuted)
                    }
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onClear, modifier = Modifier.testTag("copilot_clear_button")) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear Chat", tint = ApexTextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Ask anything about today's market or your paper portfolio.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ApexTextSecondary
                        )
                        Text(
                            "Tap a quick question below or type your own.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ApexTextMuted
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        when {
                                            msg.isUser -> ApexBlueSoft
                                            msg.isError -> ApexBear.copy(alpha = 0.14f)
                                            else -> ApexSurfaceHigh
                                        }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Column {
                                    if (msg.isStreaming && msg.text.isEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ApexBlue)
                                            Text("Thinking...", style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                                        }
                                    } else {
                                        Text(
                                            text = msg.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (msg.isError) ApexBear else ApexTextPrimary
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = MarketTime.formatIstTime(msg.timestampUtc),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        color = ApexTextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickPrompts.forEach { qp ->
                    AssistChip(
                        onClick = { if (!isStreaming) onAsk(qp) },
                        label = { Text(qp, fontSize = 11.sp, maxLines = 1) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = ApexSurface,
                            labelColor = ApexTextSecondary
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask about stocks, news, or risk...", color = ApexTextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ApexSurface,
                        unfocusedContainerColor = ApexSurface,
                        focusedBorderColor = ApexBlue,
                        unfocusedBorderColor = ApexBorder
                    ),
                    modifier = Modifier.weight(1f).testTag("copilot_input")
                )
                IconButton(
                    onClick = {
                        val q = input.trim()
                        if (q.isNotEmpty() && !isStreaming) {
                            input = ""
                            onAsk(q)
                        }
                    },
                    enabled = input.isNotBlank() && !isStreaming,
                    modifier = Modifier.testTag("copilot_send_button")
                ) {
                    if (isStreaming) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ApexBlue)
                    } else {
                        Icon(
                            Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send question",
                            tint = if (input.isNotBlank()) ApexBlue else ApexTextMuted
                        )
                    }
                }
            }
        }
    }
}
