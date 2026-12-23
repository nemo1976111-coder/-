package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.ChatMessage
import com.example.model.PublicGroupMessage
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date

@Entity(
    tableName = "local_private_messages",
    primaryKeys = ["ownerUid", "messageId"],
    indices = [Index(value = ["ownerUid", "chatId", "createdAtMs"])]
)
data class LocalPrivateMessageEntity(
    val ownerUid: String,
    val messageId: String,
    val chatId: String,
    val participantA: String,
    val participantB: String,
    val senderId: String,
    val senderName: String,
    val senderHandle: String,
    val text: String,
    val sharedPostId: String? = null,
    val sharedPostTitle: String? = null,
    val sharedPostAuthor: String? = null,
    val sharedPostAttachmentType: String? = null,
    val createdAtMs: Long
) {
    fun toModel(): ChatMessage = ChatMessage(
        id = messageId,
        chatId = chatId,
        participants = listOf(participantA, participantB).filter { it.isNotBlank() },
        senderId = senderId,
        senderName = senderName,
        senderHandle = senderHandle,
        text = text,
        sharedPostId = sharedPostId,
        sharedPostTitle = sharedPostTitle,
        sharedPostAuthor = sharedPostAuthor,
        sharedPostAttachmentType = sharedPostAttachmentType,
        createdAt = Timestamp(Date(createdAtMs))
    )
}

@Entity(
    tableName = "local_group_messages",
    primaryKeys = ["ownerUid", "messageId"],
    indices = [Index(value = ["ownerUid", "groupId", "createdAtMs"])]
)
data class LocalGroupMessageEntity(
    val ownerUid: String,
    val messageId: String,
    val groupId: String,
    val senderId: String,
    val senderName: String,
    val senderHandle: String,
    val text: String,
    val sharedPostId: String? = null,
    val sharedPostTitle: String? = null,
    val sharedPostAuthor: String? = null,
    val sharedPostAttachmentType: String? = null,
    val createdAtMs: Long
) {
    fun toModel(): PublicGroupMessage = PublicGroupMessage(
        id = messageId,
        groupId = groupId,
        senderId = senderId,
        senderName = senderName,
        senderHandle = senderHandle,
        text = text,
        sharedPostId = sharedPostId,
        sharedPostTitle = sharedPostTitle,
        sharedPostAuthor = sharedPostAuthor,
        sharedPostAttachmentType = sharedPostAttachmentType,
        createdAt = Timestamp(Date(createdAtMs))
    )
}

@Dao
interface LocalChatDao {
    @Query(
        "SELECT * FROM local_private_messages " +
            "WHERE ownerUid = :ownerUid AND chatId = :chatId " +
            "ORDER BY createdAtMs ASC, messageId ASC"
    )
    fun observePrivateMessages(ownerUid: String, chatId: String): Flow<List<LocalPrivateMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrivateMessages(items: List<LocalPrivateMessageEntity>)

    @Query("SELECT COUNT(*) FROM local_private_messages WHERE ownerUid = :ownerUid")
    fun observePrivateMessageCount(ownerUid: String): Flow<Int>

    @Query(
        "SELECT * FROM local_group_messages " +
            "WHERE ownerUid = :ownerUid AND groupId = :groupId " +
            "ORDER BY createdAtMs ASC, messageId ASC"
    )
    fun observeGroupMessages(ownerUid: String, groupId: String): Flow<List<LocalGroupMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroupMessages(items: List<LocalGroupMessageEntity>)

    @Query("SELECT COUNT(*) FROM local_group_messages WHERE ownerUid = :ownerUid")
    fun observeGroupMessageCount(ownerUid: String): Flow<Int>

    @Query(
        "SELECT (SELECT COUNT(*) FROM local_private_messages WHERE ownerUid = :ownerUid) + " +
            "(SELECT COUNT(*) FROM local_group_messages WHERE ownerUid = :ownerUid)"
    )
    fun observeTotalStoredCount(ownerUid: String): Flow<Int>

    @Query("DELETE FROM local_private_messages WHERE ownerUid = :ownerUid AND chatId = :chatId")
    suspend fun clearPrivateThread(ownerUid: String, chatId: String)

    @Query("DELETE FROM local_group_messages WHERE ownerUid = :ownerUid AND groupId = :groupId")
    suspend fun clearGroupHistory(ownerUid: String, groupId: String)
}

@Database(
    entities = [LocalPrivateMessageEntity::class, LocalGroupMessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LocalChatDatabase : RoomDatabase() {
    abstract fun localChatDao(): LocalChatDao

    companion object {
        @Volatile
        private var INSTANCE: LocalChatDatabase? = null

        fun getInstance(context: Context): LocalChatDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalChatDatabase::class.java,
                    "maktabati_local_chats.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

/**
 * Local on-device chat history repository.
 * Every row is strictly partitioned by ownerUid so switching accounts on the same device
 * never leaks or mixes messages. Firestore acts only as a temporary real-time relay.
 */
class LocalChatStore(private val dao: LocalChatDao) {

    fun observePrivateMessages(ownerUid: String, chatId: String): Flow<List<ChatMessage>> =
        dao.observePrivateMessages(ownerUid, chatId).map { list -> list.map { it.toModel() } }

    fun observeGroupMessages(ownerUid: String, groupId: String): Flow<List<PublicGroupMessage>> =
        dao.observeGroupMessages(ownerUid, groupId).map { list -> list.map { it.toModel() } }

    fun observeTotalStoredCount(ownerUid: String): Flow<Int> =
        dao.observeTotalStoredCount(ownerUid)

    suspend fun savePrivateMessage(ownerUid: String, msg: ChatMessage) {
        savePrivateMessages(ownerUid, listOf(msg))
    }

    suspend fun savePrivateMessages(ownerUid: String, messages: List<ChatMessage>) {
        if (messages.isEmpty()) return
        val entities = messages.mapNotNull { msg ->
            if (msg.id.isBlank() || msg.chatId.isBlank()) return@mapNotNull null
            val participants = msg.participants
            LocalPrivateMessageEntity(
                ownerUid = ownerUid,
                messageId = msg.id,
                chatId = msg.chatId,
                participantA = participants.getOrNull(0).orEmpty(),
                participantB = participants.getOrNull(1).orEmpty(),
                senderId = msg.senderId,
                senderName = msg.senderName,
                senderHandle = msg.senderHandle,
                text = msg.text,
                sharedPostId = msg.sharedPostId,
                sharedPostTitle = msg.sharedPostTitle,
                sharedPostAuthor = msg.sharedPostAuthor,
                sharedPostAttachmentType = msg.sharedPostAttachmentType,
                createdAtMs = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            )
        }
        if (entities.isNotEmpty()) {
            dao.upsertPrivateMessages(entities)
        }
    }

    suspend fun saveGroupMessage(ownerUid: String, msg: PublicGroupMessage) {
        saveGroupMessages(ownerUid, listOf(msg))
    }

    suspend fun saveGroupMessages(ownerUid: String, messages: List<PublicGroupMessage>) {
        if (messages.isEmpty()) return
        val entities = messages.mapNotNull { msg ->
            if (msg.id.isBlank() || msg.groupId.isBlank()) return@mapNotNull null
            LocalGroupMessageEntity(
                ownerUid = ownerUid,
                messageId = msg.id,
                groupId = msg.groupId,
                senderId = msg.senderId,
                senderName = msg.senderName,
                senderHandle = msg.senderHandle,
                text = msg.text,
                sharedPostId = msg.sharedPostId,
                sharedPostTitle = msg.sharedPostTitle,
                sharedPostAuthor = msg.sharedPostAuthor,
                sharedPostAttachmentType = msg.sharedPostAttachmentType,
                createdAtMs = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            )
        }
        if (entities.isNotEmpty()) {
            dao.upsertGroupMessages(entities)
        }
    }

    suspend fun clearPrivateThread(ownerUid: String, chatId: String) {
        dao.clearPrivateThread(ownerUid, chatId)
    }

    suspend fun clearGroupHistory(ownerUid: String, groupId: String) {
        dao.clearGroupHistory(ownerUid, groupId)
    }
}
