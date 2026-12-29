package com.arbattle.lansurvival.net

/**
 * Shared live session holder so LobbyActivity smoothly hands off the active
 * host server or client connection directly into BattleActivity with zero reconnect lag.
 */
object GameSession {
    @Volatile var server: LanServer? = null
    @Volatile var client: LanClient? = null
    @Volatile var isHost: Boolean = false
    @Volatile var isSolo: Boolean = false
    @Volatile var localPlayerId: Int = 0
    @Volatile var hostIp: String = ""

    fun clear() {
        server?.stop()
        server = null
        client?.disconnect()
        client = null
        isHost = false
        isSolo = false
        localPlayerId = 0
        hostIp = ""
    }
}
