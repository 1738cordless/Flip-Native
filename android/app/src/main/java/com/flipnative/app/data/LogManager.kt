package com.flipnative.app.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.flipnative.app.BuildConfig
import com.flipnative.app.engine.FlipNativeBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogManager {
    private val appLogs = CopyOnWriteArrayList<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun i(tag: String, msg: String) = add("I", tag, msg)
    fun w(tag: String, msg: String) = add("W", tag, msg)
    fun e(tag: String, msg: String, err: Throwable? = null) {
        val detail = if (err != null) "$msg | ${err.javaClass.simpleName}: ${err.message}" else msg
        add("E", tag, detail)
    }

    private fun add(level: String, tag: String, msg: String) {
        val ts = synchronized(timeFmt) { timeFmt.format(Date()) }
        val line = "[$ts] [$level/$tag] $msg"
        if (appLogs.size > 1000) {
            appLogs.removeAt(0)
        }
        appLogs.add(line)
    }

    fun clearAll() {
        appLogs.clear()
        runCatching { FlipNativeBridge.nativeClearLogs() }
    }

    fun buildFullReport(context: Context): String {
        val nativeDump = runCatching { FlipNativeBridge.nativeDumpLogs() }.getOrDefault("")
        val header = buildString {
            appendLine("=== Flip Native Diagnostic Report ===")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("Generated: ${Date()}")
            appendLine()
            appendLine("--- App Layer Logs ---")
            appLogs.forEach { appendLine(it) }
            appendLine()
            appendLine(StaticCoreDiagnostics.buildReportSection())
            appendLine()
            appendLine("--- Native DS/DSi Core & Builder Logs ---")
            appendLine(nativeDump.ifBlank { "(no native logs yet)" })
        }
        return header
    }

    fun copyToClipboard(context: Context): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        cm.setPrimaryClip(ClipData.newPlainText("Flip Native Logs", buildFullReport(context)))
        return true
    }

    fun shareLogs(context: Context) {
        val report = buildFullReport(context)
        val logsDir = File(context.cacheDir, "logs").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(logsDir, "flip_native_log_$stamp.txt")
        outFile.writeText(report)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Flip Native ${BuildConfig.VERSION_NAME} Diagnostic Log")
            putExtra(Intent.EXTRA_TEXT, "Attached Flip Native diagnostic report.")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Flip Native Logs"))
    }

    /** Writes [text] to cacheDir/logs/FlipNative_Benchmark_<stamp>.txt and opens a share sheet. */
    fun shareText(context: Context, subject: String, text: String) {
        val logsDir = File(context.cacheDir, "logs").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(logsDir, "FlipNative_Benchmark_$stamp.txt")
        outFile.writeText(text)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    }
}
