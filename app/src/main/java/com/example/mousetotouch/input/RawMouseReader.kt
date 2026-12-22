package com.example.mousetotouch.input

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Reads relative mouse events through getevent launched with Shizuku's shell
 * identity. Reading events is passive: it does not EVIOCGRAB the device and
 * therefore does not suppress the Android mouse pointer or native button events.
 */
class RawMouseReader(
    private val requestedDevicePath: String?,
    private val onDelta: (dx: Int, dy: Int) -> Unit,
    private val onButton: (button: MouseButton, pressed: Boolean) -> Unit,
    private val onStatus: (message: String) -> Unit
) {
    enum class MouseButton { LEFT, RIGHT, MIDDLE }

    @Volatile private var running = false
    @Volatile private var remoteProcess: Any? = null
    private var readerThread: Thread? = null

    fun start() {
        if (running) return
        running = true

        readerThread = Thread({
            try {
                val devicePath = requestedDevicePath
                    ?.trim()
                    ?.takeIf { it.matches(Regex("/dev/input/event\\d+")) }
                    ?: discoverMouseDevice()

                onStatus("Mouse encontrado em $devicePath.")
                readMouseEvents(devicePath)
                if (running) onStatus("A leitura do mouse foi encerrada.")
            } catch (error: Exception) {
                val cause = error.cause ?: error
                onStatus("Falha na captura: ${cause.message ?: cause.javaClass.simpleName}")
            } finally {
                running = false
                destroyProcess()
            }
        }, "Lala-MouseReader").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        destroyProcess()
        readerThread?.interrupt()
        readerThread = null
    }

    private fun discoverMouseDevice(): String {
        onStatus("Procurando um mouse com REL_X, REL_Y e BTN_RIGHT...")
        val process = runShizukuProcess(arrayOf("getevent", "-lp"))
        remoteProcess = process

        val output = try {
            val stream = process.javaClass.getMethod("getInputStream")
                .invoke(process) as java.io.InputStream
            stream.bufferedReader().use { it.readText() }
        } finally {
            destroyProcess()
        }

        val blocks = output.split(Regex("(?=add device\\s+\\d+:)"))
        val candidates = blocks.mapNotNull { block ->
            val path = Regex("add device\\s+\\d+:\\s*(/dev/input/event\\d+)")
                .find(block)?.groupValues?.getOrNull(1) ?: return@mapNotNull null

            val hasX = block.contains("REL_X")
            val hasY = block.contains("REL_Y")
            val hasRight = block.contains("BTN_RIGHT")
            val hasLeft = block.contains("BTN_LEFT") || block.contains("BTN_MOUSE")
            if (!hasX || !hasY || !hasRight || !hasLeft) return@mapNotNull null

            val name = Regex("name:\\s*\\\"([^\\\"]+)\\\"")
                .find(block)?.groupValues?.getOrNull(1).orEmpty()
            val score = (if (name.contains("mouse", true)) 4 else 0) +
                (if (name.contains("usb", true) || name.contains("bluetooth", true)) 2 else 0)
            Triple(path, name, score)
        }

        return candidates.maxByOrNull { it.third }?.first
            ?: throw IllegalStateException(
                "Nenhum dispositivo anunciou REL_X, REL_Y, BTN_LEFT e BTN_RIGHT. Confira o mouse e a permissão Shizuku."
            )
    }

    private fun readMouseEvents(devicePath: String) {
        val process = runShizukuProcess(arrayOf("getevent", "-lt", devicePath))
        remoteProcess = process
        val stream = process.javaClass.getMethod("getInputStream")
            .invoke(process) as java.io.InputStream
        val reader = BufferedReader(InputStreamReader(stream))

        var pendingDx = 0
        var pendingDy = 0

        try {
            while (running) {
                val line = reader.readLine() ?: break
                val eventStart = line.indexOf("EV_")
                if (eventStart < 0) continue

                val parts = line.substring(eventStart).trim()
                    .split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                if (parts.size < 3) continue

                val type = parts[0]
                val code = parts[1]
                val value = parts[2]

                when {
                    type == "EV_REL" && code == "REL_X" -> pendingDx += parseEventValue(value)
                    type == "EV_REL" && code == "REL_Y" -> pendingDy += parseEventValue(value)

                    type == "EV_SYN" && code == "SYN_REPORT" -> {
                        if (pendingDx != 0 || pendingDy != 0) {
                            onDelta(pendingDx, pendingDy)
                            pendingDx = 0
                            pendingDy = 0
                        }
                    }

                    type == "EV_KEY" -> {
                        val pressed = parseButtonState(value) ?: continue
                        when (code) {
                            "BTN_LEFT", "BTN_MOUSE" -> onButton(MouseButton.LEFT, pressed)
                            "BTN_RIGHT" -> onButton(MouseButton.RIGHT, pressed)
                            "BTN_MIDDLE" -> onButton(MouseButton.MIDDLE, pressed)
                        }
                    }
                }
            }
        } finally {
            try { reader.close() } catch (_: Exception) {}
        }
    }

    private fun parseButtonState(value: String): Boolean? = when (value.uppercase()) {
        "DOWN", "00000001", "1", "0X00000001" -> true
        "UP", "00000000", "0", "0X00000000" -> false
        // Ignore key-repeat/unknown values; they must not be treated as releases.
        else -> null
    }

    private fun parseEventValue(value: String): Int {
        val normalized = value.removePrefix("0x").removePrefix("0X")
        return normalized.toLong(16).toInt()
    }

    /**
     * Shizuku 13.1.5 still contains newProcess(), but it is deprecated and
     * scheduled for removal in API 14. Keep this isolated so it can be migrated
     * to UserService without touching the input parser.
     */
    private fun runShizukuProcess(command: Array<String>): Any {
        val shizukuClass = Class.forName("rikka.shizuku.Shizuku")
        val method = shizukuClass.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(null, command, null, null)
            ?: throw IllegalStateException("Shizuku não iniciou o processo. Confira se está ativo e autorizado.")
    }

    private fun destroyProcess() {
        val process = remoteProcess ?: return
        try {
            process.javaClass.getMethod("destroy").invoke(process)
        } catch (_: Exception) {
            // It may already have exited.
        } finally {
            remoteProcess = null
        }
    }
}
