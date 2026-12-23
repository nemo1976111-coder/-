package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BadgeConstants
import com.example.model.UserBadge
import com.example.model.UserProfile
import com.example.model.resolveUserBadges
import com.example.ui.components.StyledUserBadge
import com.example.ui.components.UserAvatarBadge
import com.example.ui.components.UserBadgesRow
import com.example.ui.components.parseBadgeColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeveloperBadgesSheet(
    users: List<UserProfile>,
    initialTargetUser: UserProfile? = null,
    isBusy: Boolean = false,
    onAwardBadge: (target: UserProfile, label: String, colorHex: String, rare: Boolean, badgeId: String?) -> Unit,
    onRemoveBadge: (target: UserProfile, badgeId: String, label: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var selectedUserId by remember(initialTargetUser) { mutableStateOf(initialTargetUser?.userId) }
    var customLabel by remember { mutableStateOf("") }
    var selectedColorHex by remember { mutableStateOf(BadgeConstants.CUSTOM_BADGE_COLORS.first()) }
    var customHexInput by remember { mutableStateOf(BadgeConstants.CUSTOM_BADGE_COLORS.first()) }

    val selectedUser = remember(users, selectedUserId) {
        users.firstOrNull { it.userId == selectedUserId } ?: initialTargetUser?.takeIf { it.userId == selectedUserId }
    }

    val filteredUsers = remember(users, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) users
        else users.filter {
            it.displayName.lowercase().contains(q) ||
                it.handle.lowercase().contains(q) ||
                it.chatCode.orEmpty().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .testTag("developer_badges_sheet")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = Color(0xFF39FF14)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "توزيع الشارات (للمطور فقط)",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedUser == null) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("ابحث بالاسم أو @المعرف أو رقم الدردشة...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dev_badge_user_search")
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredUsers, key = { it.userId }) { member ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedUserId = member.userId }
                                .testTag("dev_select_user_${member.userId}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatarBadge(displayName = member.displayName, userId = member.userId, sizeDp = 40)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = member.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val memberBadges = remember(member) { resolveUserBadges(member) }
                                    if (memberBadges.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        UserBadgesRow(badges = memberBadges, compact = true)
                                    }
                                    Text(
                                        text = buildString {
                                            append(member.handle)
                                            if (!member.chatCode.isNullOrBlank()) append(" • #${member.chatCode}")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Selected Member View
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatarBadge(displayName = selectedUser.displayName, userId = selectedUser.userId, sizeDp = 44)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedUser.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${selectedUser.handle} ${selectedUser.chatCode?.let { "• #$it" }.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FilledTonalButton(
                            onClick = { selectedUserId = null },
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("تغيير", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Current Custom Badges (removable)
                if (selectedUser.customBadges.isNotEmpty()) {
                    Text(
                        text = "الشارات الممنوحة حالياً:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        selectedUser.customBadges.forEach { badge ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(start = 4.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
                            ) {
                                StyledUserBadge(badge = badge, compact = true)
                                IconButton(
                                    onClick = { onRemoveBadge(selectedUser, badge.id, badge.label) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "إزالة ${badge.label}",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Rare White Hat Quick Award
                val alreadyWhiteHat = selectedUser.customBadges.any { it.id == BadgeConstants.WHITE_HAT_BADGE_ID }
                Button(
                    onClick = {
                        onAwardBadge(
                            selectedUser,
                            BadgeConstants.WHITE_HAT_LABEL,
                            BadgeConstants.WHITE_HAT_COLOR_HEX,
                            true,
                            BadgeConstants.WHITE_HAT_BADGE_ID
                        )
                    },
                    enabled = !isBusy && !alreadyWhiteHat,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF8FAFC),
                        contentColor = Color(0xFF0F172A)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(14.dp))
                        .testTag("award_white_hat_btn")
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (alreadyWhiteHat) "يمتلك أندر شارة (IM WHITE HAT ⬜⚪)" else "منح أندر شارة: IM WHITE HAT ⬜⚪",
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "إنشاء ومنح شارة مخصصة (Custom):",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { if (it.length <= 40) customLabel = it },
                    label = { Text("نص الشارة") },
                    placeholder = { Text("مثال: LEGEND أو بطل القراءة") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_badge_label_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "لون الشارة:",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BadgeConstants.CUSTOM_BADGE_COLORS.forEach { hex ->
                        val swatchColor = remember(hex) { parseBadgeColor(hex) }
                        val isSelected = selectedColorHex.equals(hex, ignoreCase = true)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Gray.copy(alpha = 0.5f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    selectedColorHex = hex
                                    customHexInput = hex
                                }
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (hex == "#F8FAFC") Color.Black else Color.White)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = customHexInput,
                    onValueChange = { raw ->
                        if (raw.length <= 7) {
                            customHexInput = raw
                            if (BadgeConstants.isValidHexColor(raw)) {
                                selectedColorHex = raw.uppercase()
                            }
                        }
                    },
                    label = { Text("كود اللون (Hex)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (customLabel.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "معاينة: ",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StyledUserBadge(
                            badge = UserBadge(
                                id = "preview",
                                label = customLabel.trim(),
                                colorHex = selectedColorHex,
                                rare = false,
                                awardedBy = "dev"
                            ),
                            compact = false
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = {
                        onAwardBadge(
                            selectedUser,
                            customLabel.trim(),
                            selectedColorHex,
                            false,
                            null
                        )
                        customLabel = ""
                    },
                    enabled = !isBusy && customLabel.trim().isNotEmpty() && BadgeConstants.isValidHexColor(selectedColorHex),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("award_custom_badge_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("منح الشارة المخصصة", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}
