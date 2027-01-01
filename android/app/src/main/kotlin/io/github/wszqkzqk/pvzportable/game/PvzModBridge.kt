package io.github.wszqkzqk.pvzportable.game

object PvzModBridge {
    @JvmStatic external fun nativeExecuteCommand(commandLine: String): String
    @JvmStatic external fun nativeGetRecentLogsJson(afterSeq: Long): String
    @JvmStatic external fun nativeGetStatusJson(): String
    @JvmStatic external fun nativeNotifyConfigUpdated(modId: String, configJson: String)

    fun safeExecute(commandLine: String): String =
        runCatching { nativeExecuteCommand(commandLine) }.getOrElse { "Köprü hazır değil: ${it.message}" }

    fun safeGetLogsJson(afterSeq: Long): String =
        runCatching { nativeGetRecentLogsJson(afterSeq) }.getOrDefault("[]")

    fun safeGetStatusJson(): String =
        runCatching { nativeGetStatusJson() }.getOrDefault("{}")

    fun safeNotifyConfigUpdated(modId: String, configJson: String) {
        runCatching { nativeNotifyConfigUpdated(modId, configJson) }
    }
}
