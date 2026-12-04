// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.app.ActivityManager
import android.content.Context

/** One downloadable model file (GGUF). sha256 and sizeBytes are taken from Hugging Face (LFS metadata). */
data class ModelInfo(
    val id: String,
    val title: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val minRamMb: Int,
    val note: String,
    val license: String = "Apache-2.0"
)

/** URLs pin the repository commit (resolve/<sha>/...), so size and sha256 below always match the file. */
object ModelCatalog {
    val models: List<ModelInfo> = listOf(
        ModelInfo(
            id = "qwen25coder-1_5b",
            title = "Qwen2.5-Coder 1.5B",
            fileName = "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/f86cb2c1fa58255f8052cc32aeede1b7482d4361/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1117320768L,
            sha256 = "cc324af070c2ecbfd324a30884d2f951a7ff756aba85cb811a6ec436933bb046",
            minRamMb = 3500,
            note = "Лучшее качество кода, для телефонов от 4 ГБ ОЗУ"
        ),
        ModelInfo(
            id = "qwen25coder-0_5b",
            title = "Qwen2.5-Coder 0.5B",
            fileName = "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/ebb2015119c907b064c512bf053e945850b5875f/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 491400064L,
            sha256 = "1d9614638d18024d0fbb36575a15f1302a3adf044df10345688ec4f6e1c4ff32",
            minRamMb = 2000,
            note = "Лёгкая, для слабых телефонов"
        )
    )

    fun byId(id: String?): ModelInfo? = if (id.isNullOrEmpty()) null else models.firstOrNull { it.id == id }

    /** Total RAM in MB as the system reports it (0 if unknown). */
    fun totalRamMb(ctx: Context): Long = try {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        mi.totalMem / 1048576L
    } catch (_: Exception) { 0L }

    /** Less than ~3.5 GB RAM: 0.5B, otherwise 1.5B. */
    fun recommended(ctx: Context): ModelInfo {
        val id = if (ModelLogic.needsSmallModel(totalRamMb(ctx))) "qwen25coder-0_5b" else "qwen25coder-1_5b"
        return byId(id) ?: models.first()
    }
}
