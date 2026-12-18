// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import java.io.File

/**
 * One downloadable model file (GGUF). sha256 and sizeBytes are taken from Hugging Face (LFS metadata).
 * [tier] is the slot of the auto-pick ladder ("0_5b", "1_5b", "3b", "7b", "14b"); [kvBytesPerToken] = 2 * layers * kvHeads * headDim * 2 (f16),
 * used for the RAM estimate; [fim]: the model knows the fill-in-the-middle tokens (Coder models only).
 */
data class ModelInfo(
    val id: String,
    val title: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val tier: String,
    val paramsB: Double,
    val kvBytesPerToken: Long,
    val note: String,
    val license: String = "Apache-2.0",
    val fim: Boolean = true
) {
    /** Estimated RAM in MB for a window of [nCtx] tokens: file * 1.15 + KV cache. */
    fun ramNeededMb(nCtx: Int): Long = ModelLogic.ramNeededMb(sizeBytes, kvBytesPerToken, nCtx)
}

/** URLs pin the repository commit (resolve/<sha>/...), so size and sha256 below always match the file. */
object ModelCatalog {
    val models: List<ModelInfo> = listOf(
        ModelInfo(
            id = "qwen25coder-0_5b",
            title = "Qwen2.5-Coder 0.5B",
            fileName = "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/ebb2015119c907b064c512bf053e945850b5875f/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 491400064L,
            sha256 = "1d9614638d18024d0fbb36575a15f1302a3adf044df10345688ec4f6e1c4ff32",
            tier = "0_5b", paramsB = 0.5, kvBytesPerToken = 12288L,
            note = "Лёгкая, для слабых телефонов"
        ),
        ModelInfo(
            id = "qwen25coder-1_5b",
            title = "Qwen2.5-Coder 1.5B",
            fileName = "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/f86cb2c1fa58255f8052cc32aeede1b7482d4361/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1117320768L,
            sha256 = "cc324af070c2ecbfd324a30884d2f951a7ff756aba85cb811a6ec436933bb046",
            tier = "1_5b", paramsB = 1.5, kvBytesPerToken = 28672L,
            note = "Быстрая и аккуратная, для телефонов от 3 ГБ ОЗУ"
        ),
        // 3B tier: Qwen2.5-Coder-3B is under the Qwen-research (non-commercial) license, so the 4B Apache-2.0 model is used instead.
        // It has no fill-in-the-middle training: code completion is off for it (chat and edits work).
        ModelInfo(
            id = "qwen3-4b-2507",
            title = "Qwen3 4B Instruct 2507",
            fileName = "Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
            url = "https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/a06e946bb6b655725eafa393f4a9745d460374c9/Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
            sizeBytes = 2497281120L,
            sha256 = "3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597",
            tier = "3b", paramsB = 4.0, kvBytesPerToken = 147456L,
            note = "Умнее 1.5B, для телефонов от 5 ГБ ОЗУ. Без автодополнения кода",
            fim = false
        ),
        ModelInfo(
            id = "qwen25coder-7b",
            title = "Qwen2.5-Coder 7B",
            fileName = "qwen2.5-coder-7b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-7B-Instruct-GGUF/resolve/13fb94bfda8c8cf22497dc57b78f391a9acb426a/qwen2.5-coder-7b-instruct-q4_k_m.gguf",
            sizeBytes = 4683073536L,
            sha256 = "509287f78cb4d4cf6b3843734733b914b2c158e43e22a7f4bf5e963800894d3c",
            tier = "7b", paramsB = 7.0, kvBytesPerToken = 57344L,
            note = "Лучшее качество кода, медленная: для телефонов от 8 ГБ ОЗУ"
        ),
        ModelInfo(
            id = "nanbeige43-3b",
            title = "Nanbeige4.3 3B",
            fileName = "Nanbeige4.3-3B-Q6_K.gguf",
            url = "https://huggingface.co/Nanbeige/Nanbeige4.3-3B-GGUF/resolve/fe50591c889c2beeb957f0bc39a9bec23783846f/Nanbeige4.3-3B-Q6_K.gguf",
            sizeBytes = 3722832480L,
            sha256 = "5d89fb9600b8ffa82a5291f13b5f1f7f6a3ff38d1c6158668621fbbff4bfca1c",
            tier = "3b2", paramsB = 3.0, kvBytesPerToken = 81920L,
            note = "Новая агентная модель, сильна в задачах с инструментами. Без автодополнения кода",
            fim = false
        ),
        ModelInfo(
            id = "qwen35-4b-q6",
            title = "Qwen3.5 4B (Q6)",
            fileName = "Qwen3.5-4B-Q6_K.gguf",
            url = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-4B-Q6_K.gguf",
            sizeBytes = 3525956768L,
            sha256 = "fdedd781c9ce676ab66b018ca247ff78e8a33c98098a822c1e2d5075e7718f66",
            tier = "4b", paramsB = 4.0, kvBytesPerToken = 102400L,
            note = "Новая, умнее Qwen3 4B, качество Q6. Для телефонов от 8 ГБ ОЗУ. Без автодополнения кода",
            fim = false
        ),
        ModelInfo(
            id = "qwen35-9b",
            title = "Qwen3.5 9B",
            fileName = "Qwen3.5-9B-Q4_K_M.gguf",
            url = "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/3885219b6810b007914f3a7950a8d1b469d598a5/Qwen3.5-9B-Q4_K_M.gguf",
            sizeBytes = 5680522464L,
            sha256 = "03b74727a860a56338e042c4420bb3f04b2fec5734175f4cb9fa853daf52b7e8",
            tier = "9b", paramsB = 9.0, kvBytesPerToken = 147456L,
            note = "Самая умная для топовых телефонов от 12 ГБ ОЗУ (POCO X8 Pro тянет), медленная. Без автодополнения кода",
            fim = false
        ),
        ModelInfo(
            id = "qwen25coder-14b",
            title = "Qwen2.5-Coder 14B",
            fileName = "qwen2.5-coder-14b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-Coder-14B-Instruct-GGUF/resolve/d0a692ef765eefbf2fabb130b3cb2e8917e3d225/qwen2.5-coder-14b-instruct-q4_k_m.gguf",
            sizeBytes = 8988110272L,
            sha256 = "c1e659736d89ac1065fb495330fb824d94001974a4bfa78e7270e43476a8d940",
            tier = "14b", paramsB = 14.0, kvBytesPerToken = 196608L,
            note = "Для топовых телефонов от 16 ГБ ОЗУ, очень медленная"
        )
    )

    fun byId(id: String?): ModelInfo? = if (id.isNullOrEmpty()) null else models.firstOrNull { it.id == id }

    /** Total RAM in MB as the system reports it (0 if unknown). */
    fun totalRamMb(ctx: Context): Long = try {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        mi.totalMem / 1048576L
    } catch (_: Exception) { 0L }

    /** Free bytes on the volume that holds the models (-1 if unknown). */
    fun freeBytes(ctx: Context): Long = try {
        val dir: File = ctx.applicationContext.getExternalFilesDir(null) ?: ctx.applicationContext.filesDir
        StatFs(dir.path).availableBytes
    } catch (_: Exception) { -1L }

    /** Context window the model gets on this phone (2048 / 4096 / 6144). */
    fun ctxFor(m: ModelInfo, totalMb: Long): Int = ModelLogic.ctxFor(m.paramsB, totalMb)

    /** Does the model fit the phone's RAM comfortably (at its own window size)? */
    fun fits(m: ModelInfo, totalMb: Long): Boolean = ModelLogic.fitsRam(totalMb, m.ramNeededMb(ctxFor(m, totalMb)))

    /** The next smaller model (by file size) or null. */
    fun smallerThan(m: ModelInfo): ModelInfo? = models.filter { it.sizeBytes < m.sizeBytes }.maxByOrNull { it.sizeBytes }

    /** Auto-pick by RAM and free space ([onDisk]: ids already downloaded). */
    fun recommended(ctx: Context, onDisk: Set<String> = emptySet()): ModelInfo {
        val picks = models.filter { it.tier != "14b" }.associate { it.tier to ModelLogic.Pick(it.id, it.sizeBytes) }
        val id = ModelLogic.pickId(totalRamMb(ctx), freeBytes(ctx), picks, onDisk)
        return byId(id) ?: models.first()
    }
}
