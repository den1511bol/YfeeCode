// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch

private val UiGreen = Color(0xFF4ADE80)
private val UiRed = Color(0xFFEF4444)
private val UiMuted = Color(0xFFA87F81)

/**
 * Confirmation before a download (green = accept, red = cancel). Small files over a usable network start at once; big ones, a missing
 * Wi-Fi with the "Wi-Fi only" switch on, or too little free space show a dialog first (ModelLogic.confirmKind).
 * [restart]: the running download is stuck waiting for Wi-Fi; accepting restarts it over mobile data.
 */
@Composable
fun DownloadDialog(model: ModelInfo?, restart: Boolean = false, onStarted: (Boolean) -> Unit = {}, onClose: () -> Unit) {
    if (model == null) return
    val ctx = LocalContext.current
    val onWifi = remember(model) { ModelManager.onWifi(ctx) }
    val free = remember(model) { ModelCatalog.freeBytes(ctx) }
    val total = remember { ModelCatalog.totalRamMb(ctx) }
    val kind = if (restart) ModelLogic.Confirm.NO_WIFI else ModelLogic.confirmKind(model.sizeBytes, AiPrefs.wifiOnly, onWifi, free)
    val ramWarn = !ModelCatalog.fits(model, total)
    val mobile = kind == ModelLogic.Confirm.NO_WIFI || kind == ModelLogic.Confirm.MOBILE_BIG
    val go = {
        val wifiOnly = ModelLogic.requestWifiOnly(AiPrefs.wifiOnly, mobile)
        val ok = if (restart) { ModelManager.restartDownload(ctx, model, wifiOnly); true } else ModelManager.startDownload(ctx, model, wifiOnly)
        onStarted(ok)
    }
    if (kind == ModelLogic.Confirm.NONE && !ramWarn) {
        LaunchedEffect(model) { go(); onClose() }
        return
    }
    val ramText = if (ramWarn) "\n\nТелефону может не хватить памяти для этой модели (нужно около " +
        ModelLogic.formatSize(model.ramNeededMb(ModelCatalog.ctxFor(model, total)) * 1048576L) + " ОЗУ): она может работать нестабильно или не загрузиться." else ""
    val text = (if (kind == ModelLogic.Confirm.NONE) "" else ModelLogic.confirmText(kind, model.sizeBytes, free)) + ramText
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(ModelLogic.confirmTitle(model.sizeBytes)) },
        text = { Text(text.trim()) },
        confirmButton = {
            if (kind != ModelLogic.Confirm.NO_SPACE) Button(
                onClick = { go(); onClose() },
                colors = ButtonDefaults.buttonColors(containerColor = UiGreen, contentColor = Color.Black)
            ) { Text(if (mobile) "Скачать по мобильной сети" else "Скачать") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена", color = UiRed) } }
    )
}

/** One-time offer of a smarter model for this phone (any answer closes it for good). */
@Composable
fun UpgradeOfferHost() {
    val ctx = LocalContext.current
    var offer by remember { mutableStateOf<ModelInfo?>(null) }
    var pending by remember { mutableStateOf<ModelInfo?>(null) }
    var rejected by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(2000) // prefs and ready markers are loaded by ModelManager.init
        offer = try { AiPrefs.upgradeOffer(ctx) } catch (_: Throwable) { null }
    }
    fun close() { AiPrefs.upgradeOffered = true; AiPrefs.save(ctx) }
    offer?.let { o ->
        AlertDialog(
            onDismissRequest = { close(); offer = null },
            title = { Text("Доступна более умная модель") },
            text = { Text("Для вашего телефона подходит " + o.title + " (" + ModelLogic.formatSize(o.sizeBytes) + "). Она точнее, но отвечает медленнее. Текущая модель останется, переключаться можно в настройках «ИИ-помощник».") },
            confirmButton = {
                Button(
                    onClick = { offer = null; pending = o }, // the offer is closed only when the download really starts or is declined
                    colors = ButtonDefaults.buttonColors(containerColor = UiGreen, contentColor = Color.Black)
                ) { Text("Скачать") }
            },
            dismissButton = { TextButton(onClick = { close(); offer = null }) { Text("Позже", color = UiRed) } }
        )
    }
    DownloadDialog(pending, onStarted = { rejected = !it }) { pending = null; if (!rejected) close(); rejected = false }
}

/** Model list of the settings: size, RAM need, "recommended" mark, buttons Download / Use / Delete. */
@Composable
fun ModelsSettings() {
    val ctx = LocalContext.current
    val st = ModelManager.state
    val target = ModelManager.targetId
    val activeId = AiPrefs.modelId
    // availabilityChecked is not a Compose state: poll it until the library has warmed up
    var checked by remember { mutableStateOf(LlamaBridge.availabilityChecked) }
    LaunchedEffect(checked) { while (!checked) { delay(300); checked = LlamaBridge.availabilityChecked } }
    val usable = AiPrefs.enabled && checked && LlamaBridge.available
    val onDisk = remember(st, activeId) { ModelManager.readyIds(ctx) }
    val active = remember(st, activeId) { AiPrefs.selected(ctx) }
    val rec = remember(onDisk) { ModelCatalog.recommended(ctx, onDisk) }
    val total = remember { ModelCatalog.totalRamMb(ctx) }
    val busy = st is ModelManager.State.Queued || st is ModelManager.State.WaitingWifi ||
        st is ModelManager.State.Downloading || st is ModelManager.State.Verifying
    var pending by remember { mutableStateOf<ModelInfo?>(null) }
    var restartFor by remember { mutableStateOf<ModelInfo?>(null) }
    var deleteFor by remember { mutableStateOf<ModelInfo?>(null) }
    DownloadDialog(pending) { pending = null }
    DownloadDialog(restartFor, restart = true) { restartFor = null }
    deleteFor?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("Удалить " + m.title + "?") },
            text = { Text("Файл (" + ModelLogic.formatSize(m.sizeBytes) + ") будет удалён, скачать его можно заново.") },
            confirmButton = {
                TextButton(onClick = { deleteFor = null; AiEngine.cancel(); AiEngine.unload(); ModelManager.delete(ctx, m) }) { Text("Удалить", color = UiRed) }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Отмена") } }
        )
    }
    if (checked && !LlamaBridge.available)
        Text("Библиотека ИИ недоступна на этом устройстве", color = UiRed, fontSize = 12.sp)

    // --- Source: phone model / PC model, import own GGUF ---
    var importMsg by remember { mutableStateOf("") }
    var customTick by remember { mutableStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importMsg = "Импортирую…"
            Thread {
                val err = CustomModels.import(ctx, uri)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    importMsg = err ?: "Модель импортирована, выбери её ниже кнопкой «Использовать»"
                    customTick++
                }
            }.start()
        }
    }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Модель на ПК (по сети)", modifier = Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked = AiPrefs.pcMode, onCheckedChange = { AiPrefs.pcMode = it; AiPrefs.save(ctx) })
    }
    if (AiPrefs.pcMode) {
        OutlinedTextField(
            value = AiPrefs.pcUrl, onValueChange = { AiPrefs.pcUrl = it; AiPrefs.save(ctx) },
            label = { Text("Адрес ПК, напр. 192.168.1.10:11434") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = AiPrefs.pcModel, onValueChange = { AiPrefs.pcModel = it; AiPrefs.save(ctx) },
            label = { Text("Имя модели на ПК (пусто = по умолчанию)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        )
        var testMsg by remember { mutableStateOf("") }
        Row {
            TextButton(onClick = {
                testMsg = "Проверяю…"
                Thread {
                    val err = PcClient.test(AiPrefs.pcUrl)
                    android.os.Handler(android.os.Looper.getMainLooper()).post { testMsg = err ?: "ПК отвечает, можно общаться" }
                }.start()
            }) { Text("Проверить связь", color = UiGreen) }
        }
        if (testMsg.isNotEmpty()) Text(testMsg, fontSize = 12.sp, color = UiMuted)
        Text("Ollama, LM Studio, LocalAI, llama-server: нужен OpenAI-совместимый сервер в той же Wi-Fi сети. Телефон при этом не греется, модель может быть большой.", color = UiMuted, fontSize = 11.sp)
    }
    Row(modifier = Modifier.padding(top = 6.dp)) {
        Button(
            onClick = { picker.launch(arrayOf("*/*")) },
            colors = ButtonDefaults.buttonColors(containerColor = UiGreen, contentColor = Color.Black),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
        ) { Text("Импорт GGUF-файла", fontSize = 12.sp) }
    }
    if (importMsg.isNotEmpty()) Text(importMsg, fontSize = 12.sp, color = UiMuted)
    val customs = remember(customTick, activeId) { CustomModels.list(ctx) }
    for (m in customs) {
        val isActive = m.id == activeId
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(m.title + if (isActive) " · используется" else "", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(ModelLogic.formatSize(m.sizeBytes) + " · импортированная", color = UiMuted, fontSize = 12.sp)
            Row {
                if (!isActive) Button(
                    onClick = { AiEngine.cancel(); AiEngine.unload(); AiPrefs.modelId = m.id; AiPrefs.pcMode = false; AiPrefs.save(ctx); customTick++ },
                    colors = ButtonDefaults.buttonColors(containerColor = UiGreen, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                ) { Text("Использовать", fontSize = 12.sp) }
                TextButton(onClick = { AiEngine.cancel(); AiEngine.unload(); CustomModels.delete(ctx, m.id); if (AiPrefs.modelId == m.id) { AiPrefs.modelId = ""; AiPrefs.save(ctx) }; customTick++ }) { Text("Удалить", color = UiRed) }
            }
        }
    }
    Text(
        "Скорость не важна, важнее качество: большие модели умнее, но отвечают медленно. Активна одна модель, на диске могут лежать несколько.",
        color = UiMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)
    )
    for (m in ModelCatalog.models) {
        val installed = m.id in onDisk
        val isActive = installed && m.id == active.id
        val mine = target == m.id
        val mineBusy = mine && busy
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(m.title + if (isActive) " · используется" else "", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                ModelLogic.formatSize(m.sizeBytes) + " · ОЗУ около " + ModelLogic.formatSize(m.ramNeededMb(ModelCatalog.ctxFor(m, total)) * 1048576L) +
                    (if (installed) " · скачана" else ""),
                color = UiMuted, fontSize = 12.sp
            )
            Text(m.note, color = UiMuted, fontSize = 11.sp)
            if (m.id == rec.id) Text("★ рекомендуется для вашего телефона", color = UiGreen, fontSize = 12.sp)
            else if (!ModelCatalog.fits(m, total)) Text("может не хватить памяти", color = Color(0xFFE3B341), fontSize = 11.sp)
            if (mine && st !is ModelManager.State.Ready && st !is ModelManager.State.NotDownloaded) {
                Text(st.label(), fontSize = 12.sp, color = if (st is ModelManager.State.Failed) UiRed else Color.Unspecified)
                if (st is ModelManager.State.Downloading) LinearProgressIndicator(progress = { (st.percent / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                else if (st is ModelManager.State.Verifying) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            }
            Row {
                if (installed) {
                    if (!isActive) Button(
                        onClick = { AiEngine.cancel(); AiEngine.unload(); ModelManager.setActive(ctx, m) },
                        colors = ButtonDefaults.buttonColors(containerColor = UiGreen, contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) { Text("Использовать", fontSize = 12.sp) }
                    TextButton(onClick = { deleteFor = m }) { Text("Удалить", color = UiRed) }
                } else if (mineBusy) {
                    if (st !is ModelManager.State.Verifying) TextButton(onClick = { ModelManager.cancel(ctx) }) { Text("Отмена", color = UiRed) }
                    // only a Wi-Fi-only download that is stuck without Wi-Fi: offer mobile data (progress restarts)
                    if (st is ModelManager.State.WaitingWifi) TextButton(onClick = { restartFor = m }) { Text("Wi-Fi нет, скачать по мобильной сети?", color = UiGreen, fontSize = 12.sp) }
                } else if (usable && !busy) {
                    Button(
                        onClick = { pending = m },
                        colors = ButtonDefaults.buttonColors(containerColor = UiGreen, contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) { Text(if (mine && st is ModelManager.State.Failed) "Повторить" else "Скачать", fontSize = 12.sp) }
                }
            }
        }
    }
    Text("Qwen2.5-Coder, Qwen3, Qwen3.5, Nanbeige (Apache-2.0), llama.cpp (MIT). Загрузка модели в память может занять до минуты.", color = UiMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
}
