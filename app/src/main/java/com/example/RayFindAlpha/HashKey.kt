package com.example.RayFindAlpha

import android.content.Context
import java.security.SecureRandom

/**
 * A random key created the first time the app runs and kept in the app's private storage.
 * It is sent only with calculated towers and typed into the website to see and delete them,
 * so treat it like a password. It holds no personal information.
 */
object HashKey {
    private const val PREFS = "celltower_prefs"
    private const val KEY = "user_id"   // same storage key as before, so existing keys carry over
    private const val LENGTH = 12

    // Leaves out 0/O/o and 1/l/I so it is easy to read and type.
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"

    fun get(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY, null)?.let { return it }
        val random = SecureRandom()
        val id = buildString { repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
        prefs.edit().putString(KEY, id).apply()
        return id
    }
}
