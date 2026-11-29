package com.mobilehost.app.gateway

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.mobilehost.app.core.database.AppSettingEntity
import com.mobilehost.app.core.database.SettingsDao
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Non-secret gateway configuration, as entered on the Gateway screen. */
data class GatewayEndpointConfig(
    val host: String,
    val port: Int,
    val clientName: String,
    /** True when a token is stored (the token itself is never exposed to the UI). */
    val hasToken: Boolean
)

/**
 * Persists the manual-gateway configuration in the app_settings
 * key-value table (schema v1 — no migration needed). Host, port and
 * client name are ordinary settings; the tunnel token is a credential
 * and is stored only as Android Keystore-backed ciphertext
 * ([SecureTokenStore]) — never in plain text, per the Phase 1 rule.
 */
@Singleton
class GatewaySettings @Inject constructor(
    private val settingsDao: SettingsDao,
    private val tokenStore: SecureTokenStore
) {
    /** All raw settings rows, for screens that derive maps from them. */
    val allSettings: kotlinx.coroutines.flow.Flow<List<AppSettingEntity>>
        get() = settingsDao.observeAll()

    /** domainId → route name, decoded from a settings snapshot. */
    fun routeNamesFrom(settings: List<AppSettingEntity>): Map<String, String> =
        settings.mapNotNull { setting ->
            if (setting.key.startsWith(ROUTE_KEY_PREFIX) && setting.value.isNotBlank()) {
                setting.key.removePrefix(ROUTE_KEY_PREFIX) to setting.value
            } else {
                null
            }
        }.toMap()

    suspend fun loadEndpoint(): GatewayEndpointConfig? {
        val host = settingsDao.get(KEY_HOST)?.takeIf { it.isNotBlank() } ?: return null
        val port = settingsDao.get(KEY_PORT)?.toIntOrNull() ?: DEFAULT_TUNNEL_PORT
        val clientName = settingsDao.get(KEY_CLIENT_NAME)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_CLIENT_NAME
        return GatewayEndpointConfig(host, port, clientName, tokenStore.hasToken())
    }

    /** Saves endpoint fields; a blank [token] keeps the previously stored token. */
    suspend fun saveEndpoint(host: String, port: Int, clientName: String, token: String) {
        settingsDao.put(AppSettingEntity(KEY_HOST, host.trim()))
        settingsDao.put(AppSettingEntity(KEY_PORT, port.toString()))
        settingsDao.put(AppSettingEntity(KEY_CLIENT_NAME, clientName.trim()))
        if (token.isNotBlank()) tokenStore.save(token.trim())
    }

    suspend fun loadToken(): String? = tokenStore.load()

    /** Route name chosen for one domain mapping (Domain Manager). */
    suspend fun routeNameFor(domainId: String): String? =
        settingsDao.get(routeKey(domainId))?.takeIf { it.isNotBlank() }

    suspend fun setRouteName(domainId: String, routeName: String) {
        settingsDao.put(AppSettingEntity(routeKey(domainId), routeName))
    }

    suspend fun clearRouteName(domainId: String) {
        settingsDao.delete(routeKey(domainId))
    }

    companion object {
        const val DEFAULT_TUNNEL_PORT = 7777
        const val DEFAULT_CLIENT_NAME = "MobileHost"
        const val ROUTE_KEY_PREFIX = "gateway.route."
        private const val KEY_HOST = "gateway.host"
        private const val KEY_PORT = "gateway.port"
        private const val KEY_CLIENT_NAME = "gateway.client_name"
        private fun routeKey(domainId: String) = ROUTE_KEY_PREFIX + domainId
    }
}

/**
 * Android Keystore-backed storage for the single gateway token.
 * AES/GCM with a hardware-backed key where available; the settings
 * table only ever holds "iv:ciphertext" in Base64. Failures surface
 * as exceptions/null — the token is never silently downgraded to
 * plain text.
 */
@Singleton
class SecureTokenStore @Inject constructor(
    private val settingsDao: SettingsDao
) {
    suspend fun hasToken(): Boolean = settingsDao.get(KEY_TOKEN_CIPHERTEXT) != null

    suspend fun save(token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val stored = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        settingsDao.put(AppSettingEntity(KEY_TOKEN_CIPHERTEXT, stored))
    }

    suspend fun load(): String? {
        val stored = settingsDao.get(KEY_TOKEN_CIPHERTEXT) ?: return null
        return runCatching {
            val parts = stored.split(":", limit = 2)
            require(parts.size == 2) { "Malformed stored token" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(parts[0], Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "mobilehost_gateway_token"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val KEY_TOKEN_CIPHERTEXT = "gateway.token_ciphertext"
    }
}
