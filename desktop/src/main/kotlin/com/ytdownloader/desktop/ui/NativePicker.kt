package com.ytdownloader.desktop.ui

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Native Windows pickers.
 *
 * The in-app picker could not be tuned to a look the user accepted; the system dialogs are
 * consistent with the rest of Windows and need no styling. Files go through AWT's
 * [FileDialog] (which is the real IFIleDialog on Windows), folders through the shell's
 * `FolderBrowserDialog` via PowerShell because AWT cannot pick a directory.
 */
object NativePicker {

    fun pickFile(title: String, initialPath: String): String? {
        val startDir = File(initialPath.trim().ifEmpty { System.getProperty("user.home") })
        val directory = when {
            startDir.isDirectory -> startDir
            startDir.isFile -> startDir.parentFile
            else -> null
        }
        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
        directory?.let { dialog.directory = it.absolutePath }
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return File(dialog.directory ?: directory?.absolutePath ?: "", name).absolutePath
    }

    fun pickDirectory(title: String, initialPath: String): String? {
        val start = initialPath.trim().ifEmpty { System.getProperty("user.home") }
        val escaped = start.replace("'", "''")
        val script = """
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            Add-Type -AssemblyName System.Windows.Forms | Out-Null
            ${'$'}d = New-Object System.Windows.Forms.FolderBrowserDialog
            ${'$'}d.Description = '$title'
            ${'$'}d.ShowNewFolderButton = ${'$'}true
            if (Test-Path -LiteralPath '$escaped') { ${'$'}d.SelectedPath = '$escaped' }
            if (${'$'}d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) {
                [Console]::Out.WriteLine(${'$'}d.SelectedPath)
            }
        """.trimIndent()
        return runCatching {
            val process = ProcessBuilder(
                "powershell.exe", "-NoProfile", "-STA", "-Command", script,
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
            process.waitFor(5, TimeUnit.MINUTES)
            output.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() }
        }.getOrNull()
    }
}
