package ru.anisimov.keenwg.data.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// A name selects the slot, but the authenticated payload must also match the
// paired router, certificate and exact gateway (including port and path).
internal class WorkLoginScope(val router: String, val pin: String, name: String, server: String, protocol: String) {
    init { require(router.isNotBlank() && pin.isNotBlank() && name.isNotBlank() && server.startsWith("https://")) }
    val slot = stringPreferencesKey(prefix(router) + fingerprint(name))
    val binding = fingerprint(Json.encodeToString(listOf(router, pin, name, server, protocol)))

    companion object {
        private fun fingerprint(value: String) = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
        fun prefix(router: String) = "work_login_v1_" + fingerprint(router) + "_"
    }
}

@Serializable
internal class WorkLogin(val binding: String, val user: String, val password: String) {
    override fun toString() = "WorkLogin(redacted)"
}

internal class SealedLogin(val scope: WorkLoginScope, val ciphertext: String)

internal class WorkLoginStore(
    private val store: DataStore<Preferences>,
    private val cipher: SecretCipher,
    private val matches: (Preferences, WorkLoginScope) -> Boolean,
) {
    suspend fun load(scope: WorkLoginScope): WorkLogin? = withContext(Dispatchers.IO) {
        val prefs = store.data.first()
        check(matches(prefs, scope))
        val encrypted = prefs[scope.slot] ?: return@withContext null
        Json.decodeFromString<WorkLogin>(cipher.decrypt(encrypted)).takeIf { it.binding == scope.binding }
    }

    suspend fun seal(scope: WorkLoginScope, user: String, password: String): SealedLogin = withContext(Dispatchers.IO) {
        require(user.isNotBlank() && password.isNotEmpty())
        val payload = Json.encodeToString(WorkLogin(scope.binding, user, password))
        SealedLogin(scope, cipher.encrypt(payload))
    }

    suspend fun commit(login: SealedLogin) {
        store.edit {
            check(matches(it, login.scope))
            it[login.scope.slot] = login.ciphertext
        }
    }

    suspend fun forget(scope: WorkLoginScope) {
        store.edit {
            check(matches(it, scope))
            it.remove(scope.slot)
        }
    }
}

internal fun MutablePreferences.clearWorkLogins(router: String) {
    val prefix = WorkLoginScope.prefix(router)
    asMap().keys.filter { it.name.startsWith(prefix) }.forEach { remove(stringPreferencesKey(it.name)) }
}
