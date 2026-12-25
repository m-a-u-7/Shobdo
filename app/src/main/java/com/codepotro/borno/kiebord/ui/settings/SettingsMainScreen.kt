package com.codepotro.borno.kiebord.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codepotro.borno.kiebord.R
import com.codepotro.borno.data.prefs.KiebordPreferences

@Composable
fun SettingsMainScreen(
    preferences: KiebordPreferences,
    isImeEnabled: Boolean,
    isImeSelected: Boolean,
    onOpenSettings: () -> Unit,
    onSwitchIme: () -> Unit,
    onNavigate: (SettingsScreen) -> Unit
) {
    val scrollState = rememberScrollState()
    val colors = LocalSettingsColors.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        // Activation / Status Banner (inspired by SetupStatusPreference)
        if (!isImeEnabled || !isImeSelected) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = colors.warningCardBg),
                border = BorderStroke(1.dp, colors.warningCardBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = if (!isImeEnabled) "Keyboard Disabled" else "Keyboard Not Active",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.warningCardText
                    )
                    Text(
                        text = if (!isImeEnabled) {
                            "Enable Kiebord in Android system settings to begin typing."
                        } else {
                            "Kiebord is enabled, but not set as your active input method."
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = colors.warningCardSubtext,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = if (!isImeEnabled) onOpenSettings else onSwitchIme,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.warningBtnBg,
                                contentColor = colors.warningBtnText
                            )
                        ) {
                            Icon(
                                imageVector = if (!isImeEnabled) Icons.Filled.Settings else Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (!isImeEnabled) "Turn On" else "Switch Back",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }

                        Button(
                            onClick = { onNavigate(SettingsScreen.Onboarding) },
                            modifier = Modifier.height(44.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.warningSecondaryBtnBg,
                                contentColor = colors.warningSecondaryBtnText
                            ),
                            border = BorderStroke(1.dp, colors.warningSecondaryBtnBorder)
                        ) {
                            Text(
                                text = "Setup Wizard",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = colors.activeCardBg),
                border = BorderStroke(1.dp, colors.activeCardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "Kiebord Logo",
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Kiebord is Active",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.activeCardText
                        )
                        Text(
                            text = "Ready to type in all applications",
                            fontSize = 12.sp,
                            color = colors.activeCardSubtext
                        )
                    }
                    Button(
                        onClick = { onNavigate(SettingsScreen.Onboarding) },
                        shape = CircleShape,
                        modifier = Modifier.height(36.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.activeBtnBg,
                            contentColor = colors.activeBtnText
                        ),
                        border = BorderStroke(1.dp, colors.activeBtnBorder)
                    ) {
                        Text(
                            text = "Wizard",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        GoogleAccountHomeCard(
            onOpenBackupRestore = { onNavigate(SettingsScreen.BackupRestore) }
        )

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup {
            SettingsNavigationItem(
                title = "Appearance & Themes",
                icon = Icons.Outlined.Palette,
                position = GroupPosition.TOP,
                onClick = { onNavigate(SettingsScreen.AppearanceThemes) }
            )

            SettingsNavigationItem(
                title = "Keyboard Layouts",
                icon = Icons.Outlined.Keyboard,
                position = GroupPosition.MIDDLE,
                onClick = { onNavigate(SettingsScreen.KeyboardLayouts) }
            )

            SettingsNavigationItem(
                title = "Language Extensions",
                icon = Icons.Outlined.Language,
                position = GroupPosition.MIDDLE,
                onClick = { onNavigate(SettingsScreen.LanguageExtensions) }
            )

            SettingsNavigationItem(
                title = "Preferences",
                icon = Icons.Outlined.Tune,
                position = GroupPosition.BOTTOM,
                onClick = { onNavigate(SettingsScreen.Preferences) }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup {
            SettingsNavigationItem(
                title = "Corrections & Suggestions",
                icon = Icons.Outlined.Spellcheck,
                position = GroupPosition.TOP,
                onClick = { onNavigate(SettingsScreen.CorrectionsSuggestions) }
            )

            SettingsNavigationItem(
                title = "Smart Gestures",
                icon = Icons.Outlined.Gesture,
                position = GroupPosition.MIDDLE,
                onClick = { onNavigate(SettingsScreen.SmartGestures) }
            )

            SettingsNavigationItem(
                title = "Voice Typing",
                icon = Icons.Outlined.Mic,
                position = GroupPosition.BOTTOM,
                onClick = { onNavigate(SettingsScreen.VoiceTyping) }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup {
            SettingsNavigationItem(
                title = "Clipboard",
                icon = Icons.Outlined.ContentPaste,
                position = GroupPosition.TOP,
                onClick = { onNavigate(SettingsScreen.Clipboard) }
            )

            SettingsNavigationItem(
                title = "Personal Dictionary",
                icon = Icons.AutoMirrored.Outlined.MenuBook,
                position = GroupPosition.MIDDLE,
                onClick = { onNavigate(SettingsScreen.PersonalDictionary) }
            )

            SettingsNavigationItem(
                title = "Backup & Restore",
                icon = Icons.Outlined.SettingsBackupRestore,
                position = GroupPosition.BOTTOM,
                onClick = { onNavigate(SettingsScreen.BackupRestore) }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup {
            SettingsNavigationItem(
                title = "Get Borno",
                iconResId = R.drawable.ic_borno_icon,
                position = GroupPosition.TOP,
                onClick = {
                    try {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=com.codepotro.borno")
                        )
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Could not open Play Store", Toast.LENGTH_SHORT).show()
                    }
                }
            )

            SettingsNavigationItem(
                title = "About Kiebord",
                iconResId = R.drawable.ic_launcher_foreground,
                position = GroupPosition.BOTTOM,
                onClick = { onNavigate(SettingsScreen.About) }
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}
