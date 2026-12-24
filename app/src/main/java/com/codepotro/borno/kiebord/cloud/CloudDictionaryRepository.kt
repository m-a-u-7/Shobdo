package com.codepotro.borno.kiebord.cloud

import android.content.Context
import com.codepotro.borno.data.dictionary.PersonalDictionaryEntry
import com.codepotro.borno.kiebord.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudDictionaryRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = FirebaseAuth.getInstance()

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google before using cloud sync.")
    }

    fun observeCloudEntries(): Flow<List<CloudDictionaryEntry>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/personal_dictionary"
        emitAll(
            db.collection("users").document(uid).collection("personal_dictionary")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudDictionaryEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun backupAll(entries: List<PersonalDictionaryEntry>): Result<Int> {
        val uid = auth.currentUser?.uid
        val basePath = "users/${uid ?: "unauthenticated"}/personal_dictionary"
        return try {
            val activeUid = requireUserId()
            var syncedCount = 0
            for (entry in entries) {
                val word = entry.word.trim().take(MAX_WORD_LENGTH)
                if (word.isEmpty()) continue
                val shortcut = entry.shortcut?.trim()?.lowercase()?.take(MAX_SHORTCUT_LENGTH)
                    ?.takeIf { it.isNotEmpty() }
                val lang = entry.language.lowercase().trim().let {
                    if (it in ALLOWED_LANGUAGES) it else PersonalDictionaryEntry.LANG_ALL
                }
                val docId = sanitizeDocumentId(entry.id)
                val docRef = db.collection("users").document(activeUid)
                    .collection("personal_dictionary").document(docId)

                val existingDoc = docRef.get().await()
                if (existingDoc.exists()) {
                    val updatePayload = mutableMapOf<String, Any>(
                        "word" to word,
                        "language" to lang,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (shortcut != null) {
                        updatePayload["shortcut"] = shortcut
                    } else if (existingDoc.contains("shortcut")) {
                        updatePayload["shortcut"] = FieldValue.delete()
                    }
                    docRef.update(updatePayload).await()
                } else {
                    val createPayload = mapOf(
                        "userId" to activeUid,
                        "word" to word,
                        "shortcut" to shortcut,
                        "language" to lang,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                    docRef.set(createPayload).await()
                }
                syncedCount++
            }
            Result.success(syncedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudEntry(entryId: String): Result<Unit> {
        val sanitizedId = sanitizeDocumentId(entryId)
        val docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/personal_dictionary/$sanitizedId"
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid)
                .collection("personal_dictionary").document(sanitizedId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private const val MAX_WORD_LENGTH = 500
        private const val MAX_SHORTCUT_LENGTH = 100
        private val ALLOWED_LANGUAGES = setOf("all", "bn", "en")
        private val VALID_ID_CHARS = Regex("[^a-zA-Z0-9_\\-]")

        internal fun sanitizeDocumentId(rawId: String): String {
            val cleaned = rawId.replace(VALID_ID_CHARS, "_").take(128)
            return cleaned.ifEmpty { "entry_${System.currentTimeMillis()}" }
        }
    }
}
