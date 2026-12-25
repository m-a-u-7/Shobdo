package com.codepotro.borno.kiebord.ui.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.codepotro.borno.data.dictionary.PersonalDictionaryRepository
import com.codepotro.borno.kiebord.R
import com.codepotro.borno.kiebord.cloud.CloudDictionaryEntry
import com.codepotro.borno.kiebord.cloud.CloudDictionaryRepository
import com.codepotro.borno.kiebord.cloud.CloudSyncUiState
import com.codepotro.borno.kiebord.cloud.attemptAutoSignIn
import com.codepotro.borno.kiebord.cloud.onGoogleSignInClicked
import com.codepotro.borno.kiebord.cloud.signOutGoogle
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Prominent Google Account card shown on the main Settings screen so users can
 * immediately see their sign-in status or log in with Google without hunting inside Backup.
 */
@Composable
fun GoogleAccountHomeCard(
    onOpenBackupRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalSettingsColors.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf<FirebaseUser?>(FirebaseAuth.getInstance().currentUser) }
    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var autoSignInJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        FirebaseAuth.getInstance().addAuthStateListener(listener)
        onDispose {
            FirebaseAuth.getInstance().removeAuthStateListener(listener)
        }
    }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            autoSignInJob = attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    currentUser = FirebaseAuth.getInstance().currentUser
                    authError = null
                },
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_google_account_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.cardBackground),
        border = BorderStroke(1.dp, colors.cardBorder)
    ) {
        val activeUser = currentUser
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            if (activeUser == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = "Google Account",
                            tint = colors.accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.google_account_card_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = stringResource(R.string.google_account_signed_out_subtitle),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }

                if (!authError.isNullOrBlank()) {
                    AuthErrorBanner(
                        message = authError!!,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .testTag("home_google_auth_error_text")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            autoSignInJob?.cancel()
                            autoSignInJob = null
                            isSigningIn = true
                            authError = null
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isSigningIn = false
                                    authError = null
                                    currentUser = FirebaseAuth.getInstance().currentUser
                                },
                                onAuthError = { message ->
                                    isSigningIn = false
                                    authError = message
                                },
                                scope = scope,
                                onAuthCancelled = { hint ->
                                    isSigningIn = false
                                    authError = hint
                                }
                            )
                        },
                        enabled = !isSigningIn,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("home_google_sign_in_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = Color.White
                        )
                    ) {
                        if (isSigningIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.cloud_sync_signing_in),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.cloud_sync_sign_in_button),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenBackupRestore,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.inputBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary)
                    ) {
                        Text(
                            text = "Backup",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(colors.activeCardBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = "Signed in Google account",
                            tint = colors.activeCardIcon,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeUser.displayName?.takeIf { it.isNotBlank() } ?: "Google Account",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val email = activeUser.email
                        if (!email.isNullOrBlank()) {
                            Text(
                                text = email,
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.activeCardBg)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Connected",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.activeCardIcon
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onOpenBackupRestore,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("home_open_cloud_sync_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.inputBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudSync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Backup & Sync",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    TextButton(
                        onClick = {
                            signOutGoogle(
                                credentialManager = credentialManager,
                                scope = scope,
                                onSignOutComplete = {
                                    currentUser = null
                                    authError = null
                                }
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("home_google_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.cloud_sync_sign_out_button),
                            fontSize = 13.sp,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CloudSyncSection(
    personalDictionaryRepo: PersonalDictionaryRepository,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalSettingsColors.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf<FirebaseUser?>(FirebaseAuth.getInstance().currentUser) }
    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var autoSignInJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        FirebaseAuth.getInstance().addAuthStateListener(listener)
        onDispose {
            FirebaseAuth.getInstance().removeAuthStateListener(listener)
        }
    }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            autoSignInJob = attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    currentUser = FirebaseAuth.getInstance().currentUser
                    authError = null
                },
                onUnauthenticated = { /* Stay cleanly in signed-out state */ },
                scope = scope
            )
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        SettingsCategoryHeader(title = stringResource(R.string.cloud_sync_section_title))

        val activeUser = currentUser
        if (activeUser == null) {
            SignedOutCloudCard(
                colors = colors,
                isSigningIn = isSigningIn,
                authError = authError,
                onSignInClick = {
                    autoSignInJob?.cancel()
                    autoSignInJob = null
                    isSigningIn = true
                    authError = null
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isSigningIn = false
                            authError = null
                            currentUser = FirebaseAuth.getInstance().currentUser
                        },
                        onAuthError = { message ->
                            isSigningIn = false
                            authError = message
                        },
                        scope = scope,
                        onAuthCancelled = { hint ->
                            isSigningIn = false
                            authError = hint
                        }
                    )
                }
            )
        } else {
            key(activeUser.uid) {
                SignedInCloudCard(
                    user = activeUser,
                    personalDictionaryRepo = personalDictionaryRepo,
                    credentialManager = credentialManager,
                    colors = colors,
                    onSignedOut = {
                        currentUser = null
                        authError = null
                    }
                )
            }
        }
    }
}

@Composable
private fun AuthErrorBanner(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
    ) {
        Text(
            text = message,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun SignedOutCloudCard(
    colors: SettingsColors,
    isSigningIn: Boolean,
    authError: String?,
    onSignInClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloud_sync_signed_out_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.cardBackground),
        border = BorderStroke(1.dp, colors.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudSync,
                        contentDescription = stringResource(R.string.cloud_sync_section_title),
                        tint = colors.accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cloud_sync_card_title),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(R.string.cloud_sync_signed_out_subtitle),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            if (!authError.isNullOrBlank()) {
                AuthErrorBanner(
                    message = authError,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .testTag("cloud_sync_auth_error_text")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onSignInClick,
                enabled = !isSigningIn,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("google_sign_in_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = Color.White
                )
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.cloud_sync_signing_in),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.cloud_sync_sign_in_button),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun SignedInCloudCard(
    user: FirebaseUser,
    personalDictionaryRepo: PersonalDictionaryRepository,
    credentialManager: CredentialManager,
    colors: SettingsColors,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloudRepo = remember(user.uid) { CloudDictionaryRepository(context) }

    var syncState by remember(user.uid) { mutableStateOf<CloudSyncUiState>(CloudSyncUiState.Loading) }
    var isBackingUp by remember(user.uid) { mutableStateOf(false) }
    var isRestoring by remember(user.uid) { mutableStateOf(false) }
    var actionMessage by remember(user.uid) { mutableStateOf<String?>(null) }
    var actionIsError by remember(user.uid) { mutableStateOf(false) }

    LaunchedEffect(user.uid) {
        syncState = CloudSyncUiState.Loading
        try {
            cloudRepo.observeCloudEntries().collect { entries ->
                syncState = CloudSyncUiState.Success(entries)
            }
        } catch (e: CancellationException) {
            val firestoreError = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError != null) {
                syncState = CloudSyncUiState.Error(
                    firestoreError.localizedMessage ?: "Unable to sync cloud dictionary."
                )
            } else {
                throw e
            }
        } catch (e: Exception) {
            syncState = CloudSyncUiState.Error(
                e.localizedMessage ?: "Unable to sync cloud dictionary."
            )
        }
    }

    val cloudEntries: List<CloudDictionaryEntry> = when (val state = syncState) {
        is CloudSyncUiState.Success -> state.entries
        else -> emptyList()
    }

    val statusText = when (val state = syncState) {
        CloudSyncUiState.Idle, CloudSyncUiState.Loading -> stringResource(R.string.cloud_sync_status_syncing)
        is CloudSyncUiState.Success -> "${state.entries.size} in cloud"
        is CloudSyncUiState.Error -> stringResource(R.string.cloud_sync_status_error)
    }

    val statusBg = when (syncState) {
        is CloudSyncUiState.Success -> colors.activeCardBg
        is CloudSyncUiState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        else -> colors.iconBackground
    }

    val statusFg = when (syncState) {
        is CloudSyncUiState.Success -> colors.activeCardIcon
        is CloudSyncUiState.Error -> MaterialTheme.colorScheme.error
        else -> colors.textSecondary
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloud_sync_signed_in_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.cardBackground),
        border = BorderStroke(1.dp, colors.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(colors.activeCardBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AccountCircle,
                        contentDescription = "Signed in Google account",
                        tint = colors.activeCardIcon,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user.displayName?.takeIf { it.isNotBlank() } ?: "Google Account",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val email = user.email
                    if (!email.isNullOrBlank()) {
                        Text(
                            text = email,
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(statusBg)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("cloud_sync_status_badge")
                ) {
                    Text(
                        text = statusText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusFg
                    )
                }
            }

            if (syncState is CloudSyncUiState.Error) {
                val errMsg = (syncState as CloudSyncUiState.Error).message
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errMsg,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("cloud_sync_error_text")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (isBackingUp || isRestoring) return@Button
                        isBackingUp = true
                        actionMessage = null
                        actionIsError = false
                        scope.launch {
                            val localEntries = withContext(Dispatchers.IO) {
                                personalDictionaryRepo.getAllEntries()
                            }
                            if (localEntries.isEmpty()) {
                                isBackingUp = false
                                actionMessage = "No local personal dictionary entries to back up."
                                return@launch
                            }
                            val result = cloudRepo.backupAll(localEntries)
                            isBackingUp = false
                            result.onSuccess { count ->
                                val msg = "Backed up $count words to cloud"
                                actionMessage = msg
                                actionIsError = false
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }.onFailure { error ->
                                actionMessage = error.localizedMessage ?: "Cloud backup failed."
                                actionIsError = true
                            }
                        }
                    },
                    enabled = !isBackingUp && !isRestoring,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cloud_backup_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = Color.White
                    )
                ) {
                    if (isBackingUp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.cloud_sync_backup_button),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (isBackingUp || isRestoring) return@OutlinedButton
                        if (cloudEntries.isEmpty()) {
                            actionMessage = "No cloud entries available to restore yet."
                            actionIsError = false
                            return@OutlinedButton
                        }
                        isRestoring = true
                        actionMessage = null
                        actionIsError = false
                        scope.launch {
                            val restoredCount = withContext(Dispatchers.IO) {
                                var count = 0
                                for (entry in cloudEntries) {
                                    if (entry.word.isBlank()) continue
                                    personalDictionaryRepo.addOrUpdate(
                                        word = entry.word,
                                        shortcut = entry.shortcut,
                                        language = entry.language,
                                        existingId = entry.id.takeIf { it.isNotBlank() }
                                    )
                                    count++
                                }
                                count
                            }
                            isRestoring = false
                            val msg = "Restored $restoredCount words from cloud"
                            actionMessage = msg
                            actionIsError = false
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isBackingUp && !isRestoring && syncState is CloudSyncUiState.Success,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cloud_restore_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.inputBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = colors.textPrimary
                    )
                ) {
                    if (isRestoring) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.cloud_sync_restore_button),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            if (!actionMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = actionMessage!!,
                    fontSize = 12.sp,
                    color = if (actionIsError) MaterialTheme.colorScheme.error else colors.activeCardSubtext,
                    modifier = Modifier.testTag("cloud_sync_action_message")
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        signOutGoogle(
                            credentialManager = credentialManager,
                            scope = scope,
                            onSignOutComplete = onSignedOut
                        )
                    },
                    enabled = !isBackingUp && !isRestoring,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("google_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.cloud_sync_sign_out_button),
                        fontSize = 13.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}
