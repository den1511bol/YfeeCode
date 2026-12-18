// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * Imported GGUF models: any file the user picks (own fine-tune, a download from Hugging Face, ...).
 * Files are copied into models/custom-<name>.gguf after a GGUF magic check, then behave like catalog models.
 * The active imported model is stored in AiPrefs.modelId as "custom:<fileName>".
 */
object CustomModels {
    const val PREFIX = "custom:"

    fun dir(ctx: Context): File? =
        ctx.applicationContext.getExternalFilesDir(null)?.let { File(it, "models").apply { mkdirs() } }

    fun isCustomId(id: String?): Boolean = id != null && id.startsWith(PREFIX)

    fun fileOf(ctx: Context, id: String): File? {
        if (!isCustomId(id)) return null
        val name = id.removePrefix(PREFIX)
        if (name.contains("/") || name.contains("..")) return null
        return dir(ctx)?.let { File(it, name) }?.takeIf { it.isFile && it.length() > 0 }
    }

    /** All imported models on disk as ModelInfo rows (params estimated from file size). */
    fun list(ctx: Context): List<ModelInfo> {
        val d = dir(ctx) ?: return emptyList()
        return (d.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("custom-") && it.name.endsWith(".gguf") && it.length() > 0 }
            .sortedBy { it.name }
            .map { info(it) }
    }

    fun info(f: File): ModelInfo {
        val title = f.name.removePrefix("custom-").removeSuffix(".gguf")
        val params = (f.length() / 700_000_000.0).coerceIn(0.5, 70.0)
        return ModelInfo(
            id = PREFIX + f.name,
            title = title,
            fileName = f.name,
            url = "",
            sizeBytes = f.length(),
            sha256 = "",
            tier = "custom",
            paramsB = params,
            kvBytesPerToken = 102400L,
            note = "Импортированная модель",
            fim = false
        )
    }

    fun byId(ctx: Context, id: String?): ModelInfo? = fileOf(ctx, id ?: "")?.let { info(it) }

    /**
     * Copies the picked file into the models dir. Returns an error text or null on success.
     * Checks the GGUF magic before copying the whole file.
     */
    fun import(ctx: Context, uri: Uri): String? {
        val app = ctx.applicationContext
        val d = dir(app) ?: return "Нет доступа к памяти устройства"
        var name = "model.gguf"
        try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { name = it }
            }
        } catch (_: Throwable) { }
        if (!name.endsWith(".gguf", true)) return "Нужен файл .gguf, а выбран: $name"
        val safe = "custom-" + name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(d, safe)
        val tmp = File(d, safe + ".tmp")
        return try {
            app.contentResolver.openInputStream(uri)?.use { ins ->
                val magic = ByteArray(4)
                val n = ins.read(magic)
                if (n < 4 || String(magic, Charsets.US_ASCII) != "GGUF")
                    return "Это не GGUF-модель (нет заголовка GGUF). Скачай GGUF-версию с Hugging Face."
                tmp.outputStream().use { os ->
                    os.write(magic)
                    ins.copyTo(os, 1 shl 20)
                }
            } ?: return "Не удалось открыть файл"
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
            null
        } catch (e: Throwable) {
            try { tmp.delete() } catch (_: Throwable) { }
            "Ошибка импорта: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun delete(ctx: Context, id: String) {
        try { fileOf(ctx, id)?.delete() } catch (_: Throwable) { }
    }
}
