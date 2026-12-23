package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AttachmentType
import com.example.model.BookCategory
import com.example.model.BookPost
import com.example.model.UserCollection
import com.example.model.UserProfile
import com.example.ui.components.BookPostCard
import com.example.ui.components.EmptyStateView
import com.example.viewmodel.SearchFilterState

@Composable
fun SearchScreen(
    allPosts: List<BookPost>,
    filteredPosts: List<BookPost>,
    filterState: SearchFilterState,
    currentUserId: String,
    likedPostIds: Set<String>,
    followingIds: Set<String>,
    collections: List<UserCollection>,
    vaultBookIds: Set<String>,
    downloadingVaultIds: Set<String>,
    onQueryChange: (String) -> Unit,
    onCategoryChange: (String?) -> Unit,
    onAuthorFilterChange: (String) -> Unit,
    onAttachmentFilterChange: (AttachmentType?) -> Unit,
    onClearFilters: () -> Unit,
    onLikeClick: (BookPost) -> Unit,
    onCommentClick: (BookPost) -> Unit,
    onSaveClick: (BookPost) -> Unit,
    onFollowClick: (String) -> Unit,
    onPublisherClick: (String) -> Unit,
    onImageClick: (BookPost) -> Unit,
    onOpenPdfClick: (BookPost) -> Unit,
    onDownloadEncryptedClick: (BookPost) -> Unit,
    usersById: Map<String, UserProfile> = emptyMap()
) {
    val savedPostIds = remember(collections) { collections.flatMap { it.postIds }.toSet() }
    val availableAuthors = remember(allPosts) {
        allPosts.map { it.bookAuthor.trim() }.filter { it.isNotEmpty() }.distinct().take(12)
    }
    val hasActiveFilters = filterState.query.isNotBlank() ||
        filterState.selectedCategory != null ||
        filterState.authorFilter.isNotBlank() ||
        filterState.attachmentFilter != null

    Column(modifier = Modifier.fillMaxSize()) {
        Card(
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "البحث والفلاتر الدقيقة",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (hasActiveFilters) {
                        TextButton(
                            onClick = onClearFilters,
                            modifier = Modifier.testTag("clear_filters_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FilterAltOff,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("مسح الفلاتر")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = filterState.query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("ابحث بالعنوان، النبذة، أو @المعرف...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (filterState.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_query_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = filterState.authorFilter,
                    onValueChange = onAuthorFilterChange,
                    label = { Text("فلترة دقيقة حسب اسم المؤلف") },
                    placeholder = { Text("أدخل اسم المؤلف...") },
                    leadingIcon = { Icon(Icons.Default.PersonSearch, contentDescription = null) },
                    trailingIcon = {
                        if (filterState.authorFilter.isNotEmpty()) {
                            IconButton(onClick = { onAuthorFilterChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "مسح المؤلف")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("author_filter_input")
                )

                if (availableAuthors.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableAuthors) { author ->
                            AssistChip(
                                onClick = {
                                    onAuthorFilterChange(
                                        if (filterState.authorFilter == author) "" else author
                                    )
                                },
                                label = { Text(author, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "التصنيف (النوع):",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = filterState.selectedCategory == null,
                            onClick = { onCategoryChange(null) },
                            label = { Text("كل الأنواع") }
                        )
                    }
                    items(BookCategory.entries) { category ->
                        FilterChip(
                            selected = filterState.selectedCategory == category.labelAr,
                            onClick = {
                                onCategoryChange(
                                    if (filterState.selectedCategory == category.labelAr) null else category.labelAr
                                )
                            },
                            label = { Text(category.labelAr) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = filterState.attachmentFilter == null,
                        onClick = { onAttachmentFilterChange(null) },
                        label = { Text("الكل") }
                    )
                    FilterChip(
                        selected = filterState.attachmentFilter == AttachmentType.IMAGE,
                        onClick = {
                            onAttachmentFilterChange(
                                if (filterState.attachmentFilter == AttachmentType.IMAGE) null else AttachmentType.IMAGE
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Image, null, Modifier.size(16.dp)) },
                        label = { Text("صور") }
                    )
                    FilterChip(
                        selected = filterState.attachmentFilter == AttachmentType.PDF,
                        onClick = {
                            onAttachmentFilterChange(
                                if (filterState.attachmentFilter == AttachmentType.PDF) null else AttachmentType.PDF
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, Modifier.size(16.dp)) },
                        label = { Text("PDF / DjVu") }
                    )
                }
            }
        }

        Text(
            text = "النتائج: ${filteredPosts.size} كتاب",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        if (filteredPosts.isEmpty()) {
            EmptyStateView(
                title = "لا توجد نتائج مطابقة",
                subtitle = "جرّب تغيير اسم المؤلف أو اختيار تصنيف آخر",
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredPosts, key = { it.id }) { post ->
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
                        publisherProfile = usersById[post.authorId]
                    )
                }
            }
        }
    }
}
