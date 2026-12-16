package com.guardianai.app.data

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

data class UserSession(
    val userId: Int,
    val name: String,
    val email: String,
    val role: UserRole,
    val familyId: Int?,
    val deviceId: Int?,
)

class TokenStore(context: Context) {
    private val preferences = EncryptedSharedPreferences.create(
        context,
        "guardian_secure_storage",
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    @Synchronized
    fun save(response: AuthResponse) {
        val savedUserId = preferences.getInt(KEY_USER_ID, NO_ID)
        val savedRole = preferences.getString(KEY_ROLE, null)
        val savedDeviceId = preferences.getInt(KEY_DEVICE_ID, NO_ID)
        val retainPairedDevice = response.user.id == savedUserId &&
            response.user.role == UserRole.CHILD &&
            savedRole == UserRole.CHILD.name &&
            savedDeviceId != NO_ID
        preferences.edit()
            .putString(KEY_ACCESS_TOKEN, response.access_token)
            .putString(KEY_REFRESH_TOKEN, response.refresh_token)
            .putInt(KEY_USER_ID, response.user.id)
            .putString(KEY_NAME, response.user.name)
            .putString(KEY_EMAIL, response.user.email)
            .putString(KEY_ROLE, response.user.role.name)
            .putInt(KEY_FAMILY_ID, response.user.family_id ?: NO_ID)
            .apply {
                if (retainPairedDevice) putInt(KEY_DEVICE_ID, savedDeviceId)
                else remove(KEY_DEVICE_ID)
            }
            .apply()
    }

    @Synchronized
    fun currentSession(): UserSession? {
        val userId = preferences.getInt(KEY_USER_ID, NO_ID)
        val role = when (preferences.getString(KEY_ROLE, null)) {
            UserRole.PARENT.name -> UserRole.PARENT
            UserRole.CHILD.name -> UserRole.CHILD
            UserRole.ADMIN.name -> UserRole.ADMIN
            else -> null
        }
        if (userId == NO_ID || role == null || accessToken() == null) return null
        val familyId = preferences.getInt(KEY_FAMILY_ID, NO_ID)
        val deviceId = preferences.getInt(KEY_DEVICE_ID, NO_ID)
        return UserSession(
            userId = userId,
            name = preferences.getString(KEY_NAME, "").orEmpty(),
            email = preferences.getString(KEY_EMAIL, "").orEmpty(),
            role = role,
            familyId = familyId.takeUnless { it == NO_ID },
            deviceId = deviceId.takeUnless { it == NO_ID },
        )
    }

    @Synchronized
    fun savePairing(familyId: Int, deviceId: Int) {
        preferences.edit()
            .putInt(KEY_FAMILY_ID, familyId)
            .putInt(KEY_DEVICE_ID, deviceId)
            .apply()
    }

    @Synchronized
    fun accessToken(): String? = preferences.getString(KEY_ACCESS_TOKEN, null)

    @Synchronized
    fun refreshToken(): String? = preferences.getString(KEY_REFRESH_TOKEN, null)

    @Synchronized
    fun saveRefreshedTokens(response: AuthResponse) {
        preferences.edit()
            .putString(KEY_ACCESS_TOKEN, response.access_token)
            .putString(KEY_REFRESH_TOKEN, response.refresh_token)
            .apply()
    }

    @Synchronized
    fun databasePassphrase(): ByteArray {
        val existing = preferences.getString(KEY_DATABASE_PASSPHRASE, null)
        if (existing != null) return Base64.decode(existing, Base64.NO_WRAP)

        val randomBytes = ByteArray(32).also(SecureRandom()::nextBytes)
        val encoded = Base64.encodeToString(randomBytes, Base64.NO_WRAP)
        if (!preferences.edit().putString(KEY_DATABASE_PASSPHRASE, encoded).commit()) {
            throw IllegalStateException("Could not save the encrypted database key.")
        }
        return randomBytes
    }

    @Synchronized
    fun clearSession() {
        preferences.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_NAME)
            .remove(KEY_EMAIL)
            .remove(KEY_ROLE)
            .remove(KEY_FAMILY_ID)
            .remove(KEY_DEVICE_ID)
            .apply()
    }

    private companion object {
        const val NO_ID = -1
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        const val KEY_USER_ID = "user_id"
        const val KEY_NAME = "name"
        const val KEY_EMAIL = "email"
        const val KEY_ROLE = "role"
        const val KEY_FAMILY_ID = "family_id"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_DATABASE_PASSPHRASE = "database_passphrase"
    }
}
