// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Text prompt that uses the in-app keyboard (no system IME). */
@Composable
fun NameDialog(title: String, initial: String = "", onOk: (String) -> Unit, onCancel: () -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val fxc = rememberTypingFxController()
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF240B0B)).padding(8.dp)) {
            Text(title, color = Color.White, modifier = Modifier.padding(8.dp))
            TypingFxBox(fxc, Modifier.fillMaxWidth().height(48.dp), shake = false) {
                Text(
                    value + "▏", color = Color(0xFFEF4444), fontFamily = FontFamily.Monospace, maxLines = 1,
                    modifier = Modifier.fillMaxSize().background(Color(0xFF120606)).padding(12.dp)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Отмена") }
                TextButton(onClick = { if (value.isNotBlank()) onOk(value.trim()) }) { Text("OK") }
            }
            DevKeyboard(
                onText = {
                    value += it.replace("()", "(").replace("[]", "[").replace("{}", "{")
                    fxc.typed(fxc.kindOf(it))
                },
                onCmd = { c ->
                    when (c) {
                        Cmd.BACK -> if (value.isNotEmpty()) { value = value.dropLast(1); fxc.typed(FxKind.BACK) }
                        Cmd.ENTER -> if (value.isNotBlank()) onOk(value.trim()) // no ENTER sound: the dialog closes at once and would cut it off
                        else -> {}
                    }
                }
            )
        }
    }
}
