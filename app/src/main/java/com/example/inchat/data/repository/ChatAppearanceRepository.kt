package com.example.inchat.data.repository

import android.content.Context
import android.util.Log

import com.example.inchat.InChatApplication
import com.example.inchat.ui.chat.ChatTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

class ChatAppearanceRepository {

    companion object {
        private const val PREFS_NAME = "inchat_chat_themes"
        private val themeCache = ConcurrentHashMap<String, String>()
    }

    private fun prefs() =
        InChatApplication.instance.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getCachedTheme(chatId: String): String? {
        if (chatId.isBlank()) return null
        return themeCache[chatId] ?: prefs().getString(chatId, null)?.takeIf(String::isNotBlank)?.also {
            themeCache[chatId] = it
        }
    }

    private fun cacheTheme(chatId: String, themeId: String?) {
        if (chatId.isBlank()) return
        if (themeId.isNullOrBlank()) {
            themeCache.remove(chatId)
            prefs().edit().remove(chatId).apply()
        } else {
            themeCache[chatId] = themeId
            prefs().edit().putString(chatId, themeId).apply()
        }
    }

    private val database =
        FirebaseDatabase.getInstance()

    private val auth =
        FirebaseAuth.getInstance()

    fun observeTheme(
        chatId: String
    ): Flow<String?> =
        callbackFlow {

            val themeRef =
                database
                    .getReference(
                        "chats"
                    )
                    .child(
                        chatId
                    )
                    .child(
                        "appearance"
                    )
                    .child(
                        "themeId"
                    )


            val listener =
                object :
                    ValueEventListener {

                    override fun onDataChange(
                        snapshot:
                        DataSnapshot
                    ) {

                        val themeId =
                            snapshot.getValue(
                                String::class.java
                            )

                        cacheTheme(chatId, themeId)
                        trySend(
                            themeId
                        )
                    }

                    override fun onCancelled(
                        error:
                        DatabaseError
                    ) {
                        /*
                         * Permission/read failures should not escape into
                         * collectAsState and crash the Compose destination.
                         * The caller can keep the default theme.
                         */
                        Log.w(
                            "ChatAppearanceRepository",
                            "Theme listener cancelled for $chatId: ${error.message}"
                        )
                        trySend(null)
                        close()
                    }
                }

            themeRef.addValueEventListener(
                listener
            )

            awaitClose {

                themeRef.removeEventListener(
                    listener
                )
            }
        }

    suspend fun setTheme(
        chatId: String,
        currentUserId: String,
        themeId: String
    ): Result<Unit> {

        return try {

            if (
                chatId.isBlank() ||
                currentUserId.isBlank()
            ) {

                return Result.failure(
                    IllegalArgumentException(
                        "Invalid chat information"
                    )
                )
            }

            if (
                !ChatTheme.isValidId(
                    themeId
                )
            ) {

                return Result.failure(
                    IllegalArgumentException(
                        "Invalid chat theme"
                    )
                )
            }

            val firebaseUser =
                auth.currentUser

            if (
                firebaseUser == null ||
                firebaseUser.uid !=
                currentUserId
            ) {

                return Result.failure(
                    IllegalStateException(
                        "Authentication state is invalid"
                    )
                )
            }

            val themeRef =
                database
                    .getReference("chats")
                    .child(chatId)
                    .child("appearance")
                    .child("themeId")

            try {
                themeRef
                    .setValue(themeId)
                    .await()
                cacheTheme(chatId, themeId)
            } catch (primaryError: Exception) {
                val legacyId =
                    ChatTheme.legacyIdFor(themeId)

                if (
                    legacyId.isNullOrBlank() ||
                    legacyId == themeId
                ) {
                    throw primaryError
                }

                /*
                 * Keep compatibility with older deployed Firebase rules
                 * that still accept the original theme storage IDs.
                 */
                themeRef
                    .setValue(legacyId)
                    .await()
                cacheTheme(chatId, legacyId)
            }

            Result.success(Unit)

        } catch (
            e: Exception
        ) {

            Result.failure(
                e
            )
        }
    }
}