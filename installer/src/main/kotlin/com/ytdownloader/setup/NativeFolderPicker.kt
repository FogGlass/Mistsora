package com.ytdownloader.setup

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * System folder picker for the installer.
 *
 * The installer used to draw its own directory browser; switching to the shell dialog keeps
 * setup consistent with the application and removes a whole custom widget.
 */
object NativeFolderPicker {

    fun pick(title: String, initialPath: String): String? {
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
        }.getOrNull()?.takeIf { File(it).isDirectory }
    }
}
