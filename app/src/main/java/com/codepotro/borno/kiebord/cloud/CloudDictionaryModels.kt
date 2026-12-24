package com.codepotro.borno.kiebord.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudDictionaryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val word: String = "",
    val shortcut: String? = null,
    val language: String = "all",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface CloudSyncUiState {
    data object Idle : CloudSyncUiState
    data object Loading : CloudSyncUiState
    data class Success(val entries: List<CloudDictionaryEntry>) : CloudSyncUiState
    data class Error(val message: String) : CloudSyncUiState
}
