package com.brucewifi.deck.core

import android.content.Context
import com.brucewifi.protocol.Vault
import java.io.File

/**
 * Persists the network-keyed [Vault] as plaintext JSON in the app's private internal
 * storage (`filesDir/vault.json`). Single-user local pentest notebook — no encryption
 * (see plan). All IO is wrapped: a missing or corrupt file yields an empty vault.
 */
class VaultRepository(context: Context) {
    private val file = File(context.filesDir, "vault.json")

    fun load(): Vault =
        runCatching { if (file.exists()) Vault.fromJson(file.readText()) else Vault() }.getOrDefault(Vault())

    fun save(v: Vault) { runCatching { file.writeText(v.toJson()) } }
}
