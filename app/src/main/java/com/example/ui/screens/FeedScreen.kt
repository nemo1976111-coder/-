package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BookCategory
import com.example.model.BookPost
import com.example.model.UiState
import com.example.model.UserCollection
import com.example.model.UserProfile
import com.example.ui.components.BookPostCard
import com.example.ui.components.EmptyStateView

@Composable
fun FeedScreen(
    postsState: UiState<List<BookPost>>,
    selectedCategory: String?,
    currentUserId: String,
    likedPostIds: Set<String>,
    followingIds: Set<String>,
    collections: List<UserCollection>,
    vaultBookIds: Set<String>,
    downloadingVaultIds: Set<String>,
    onSelectCategory: (String?) -> Unit,
    onPublishClick: () -> Unit,
    onLikeClick: (BookPost) -> Unit,
    onCommentClick: (BookPost) -> Unit,
    onSaveClick: (BookPost) -> Unit,
    onFollowClick: (String) -> Unit,
    onPublisherClick: (String) -> Unit,
    onImageClick: (BookPost) -> Unit,
    onOpenPdfClick: (BookPost) -> Unit,
    onDownloadEncryptedClick: (BookPost) -> Unit,
    onDeleteClick: (BookPost) -> Unit,
    canPublish: Boolean = false,
    usersById: Map<String, UserProfile> = emptyMap()
) {
    val savedPostIds = remember(collections) { collections.flatMap { it.postIds }.toSet() }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Editorial School Library Banner Header
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)
                                )
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.AutoStories,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(id = R.string.full_library_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "المنشورات العامة لجميع الأعضاء",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Category Chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { onSelectCategory(null) },
                        label = { Text("الكل") },
                        modifier = Modifier.testTag("feed_cat_all")
                    )
                }
                items(BookCategory.entries, key = { it.name }) { category ->
                    FilterChip(
                        selected = selectedCategory == category.labelAr,
                        onClick = {
                            onSelectCategory(
                                if (selectedCategory == category.labelAr) null else category.labelAr
                            )
                        },
                        label = { Text(category.labelAr) },
                        modifier = Modifier.testTag("feed_cat_${category.name}")
                    )
                }
            }

            when (postsState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = postsState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    val filtered = remember(postsState.data, selectedCategory) {
                        if (selectedCategory == null) {
                            postsState.data
                        } else {
                            postsState.data.filter { it.category == selectedCategory }
                        }
                    }

                    if (filtered.isEmpty()) {
                        EmptyStateView(
                            title = "لا توجد كتب منشورة بعد",
                            subtitle = if (canPublish) {
                                "اضغط على زر نشر كتاب لإضافة أول كتاب في مكتبتي."
                            } else {
                                "ستظهر الكتب هنا فور نشرها من قبل مسؤولي مكتبتي."
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = if (canPublish) 92.dp else 24.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.id }, contentType = { it.attachmentType }) { post ->
                                BookPostCard(
                                    post = post,
                                    currentUserId = currentUserId,
                                    isLiked = likedPostIds.contains(post.id),
                                    isSavedInAnyList = savedPostIds.contains(post.id),
                                    isFollowingAuthor = followingIds.contains(post.authorId),
                                    onLikeClick = { onLikeClick(post) },
                                    onCommentClick = { onCommentClick(post) },
                                    onSaveClick = { onSaveClick(post) },
                                    onFollowClick = { onFollowClick(post.authorId) },
                                    onPublisherClick = { onPublisherClick(post.authorId) },
                                    onImageClick = { onImageClick(post) },
                                    onOpenPdfClick = { onOpenPdfClick(post) },
                                    isSavedEncrypted = vaultBookIds.contains(post.id),
                                    isDownloadingEncrypted = downloadingVaultIds.contains(post.id),
                                    onDownloadEncryptedClick = { onDownloadEncryptedClick(post) },
                                    onDeleteClick = if (post.authorId == currentUserId) {
                                        { onDeleteClick(post) }
                                    } else null,
                                    publisherProfile = usersById[post.authorId]
                                )
                            }
                        }
                    }
                }
            }
        }

        if (canPublish) {
            ExtendedFloatingActionButton(
                onClick = onPublishClick,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(id = R.string.publish_book)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("publish_fab")
            )
        }
    }
}
