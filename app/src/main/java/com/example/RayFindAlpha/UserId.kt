package com.example.RayFindAlpha

import android.content.Context
import java.security.SecureRandom

/**
 * A random ID created the first time the app runs and kept in the app's private storage.
 * It is sent with every upload and typed into the website to see and delete your own towers,
 * so treat it like a password. It has no personal information in it.
 */
object UserId {
    private const val PREFS = "celltower_prefs"
    private const val KEY = "user_id"
    private const val LENGTH = 12

    // Leaves out 0/O/o and 1/l/I so the ID is easy to read and type on the website.
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"

    fun get(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY, null)?.let { return it }

        val random = SecureRandom()
        val id = buildString {
            repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }
        prefs.edit().putString(KEY, id).apply()
        return id
    }
}