package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: String = "local_owner",
    val displayName: String,
    val phoneNumber: String,
)

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val lastMessage: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val text: String,
    val model: String,
    val status: String,
    val toolCallsJson: String,
    val codeBlocksJson: String,
    val mediaPath: String = "",
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "code_modules")
data class CodeModuleEntity(
    @PrimaryKey val moduleId: String,
    val filename: String,
    val language: String,
    val summary: String,
    val code: String,
    val version: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "automation_tasks")
data class AutomationTaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val status: String,
    val details: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "direct_chats")
data class DirectChatEntity(
    @PrimaryKey val id: String,
    val peerName: String,
    val peerPhone: String,
    val lastMessage: String,
    val updatedAtMs: Long,
)

@Entity(tableName = "direct_messages")
data class DirectMessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val createdAtMs: Long,
)

@Entity(tableName = "daily_actions")
data class DailyActionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val details: String,
    val actionType: String,
    val target: String,
    val scheduledTime: String,
    val scheduledForMs: Long,
    val status: String,
    val aiResult: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "story_projects")
data class StoryProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val storyPrompt: String,
    val style: String,
    val caption: String,
    val hashtags: String,
    val scenesJson: String,
    val videoPath: String,
    val videoUri: String,
    val status: String,
    val likesCount: Int,
    val viewsCount: Int,
    val socialNotes: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Dao
interface WorkspaceDao {
    // Profile
    @Query("SELECT * FROM user_profile WHERE id = 'local_owner' LIMIT 1")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 'local_owner' LIMIT 1")
    suspend fun getProfile(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    // Conversations
    @Query("SELECT * FROM conversations ORDER BY updatedAtMs DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Query("UPDATE conversations SET lastMessage = :preview, updatedAtMs = :now WHERE id = :id")
    suspend fun updateConversationPreview(id: String, preview: String, now: Long)

    @Query("UPDATE conversations SET title = :title, lastMessage = :preview, updatedAtMs = :now WHERE id = :id")
    suspend fun updateConversationTitleAndPreview(id: String, title: String, preview: String, now: Long)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteMessagesForConversation(conversationId: String)

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversation(conversationId: String)

    // Messages
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAtMs ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("SELECT mediaPath FROM messages WHERE conversationId = :conversationId AND mediaPath != ''")
    suspend fun getMessageMediaPaths(conversationId: String): List<String>

    @Query("UPDATE messages SET status = :status, updatedAtMs = :now WHERE id = :messageId")
    suspend fun updateMessageStatus(messageId: String, status: String, now: Long)

    // Dynamic Code Modules
    @Query("SELECT * FROM code_modules ORDER BY updatedAtMs DESC")
    fun observeModules(): Flow<List<CodeModuleEntity>>

    @Query("SELECT * FROM code_modules ORDER BY updatedAtMs DESC")
    suspend fun listModules(): List<CodeModuleEntity>

    @Query("SELECT * FROM code_modules WHERE moduleId = :moduleId LIMIT 1")
    suspend fun getModule(moduleId: String): CodeModuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModule(module: CodeModuleEntity)

    @Query("DELETE FROM code_modules WHERE moduleId = :moduleId")
    suspend fun deleteModule(moduleId: String)

    // Automation Tasks
    @Query("SELECT * FROM automation_tasks ORDER BY updatedAtMs DESC")
    fun observeTasks(): Flow<List<AutomationTaskEntity>>

    @Query("SELECT * FROM automation_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTask(taskId: String): AutomationTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: AutomationTaskEntity)

    @Query("UPDATE automation_tasks SET status = :status, details = :details, updatedAtMs = :now WHERE id = :taskId")
    suspend fun updateTask(taskId: String, status: String, details: String, now: Long)

    @Query("DELETE FROM automation_tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: String)

    // Local Contacts / Direct Chats
    @Query("SELECT * FROM direct_chats ORDER BY updatedAtMs DESC")
    fun observeDirectChats(): Flow<List<DirectChatEntity>>

    @Query("SELECT * FROM direct_chats WHERE peerPhone = :normalizedPhone LIMIT 1")
    suspend fun findDirectChatByPhone(normalizedPhone: String): DirectChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDirectChat(chat: DirectChatEntity)

    @Query("UPDATE direct_chats SET lastMessage = :preview, updatedAtMs = :now WHERE id = :chatId")
    suspend fun updateDirectChatPreview(chatId: String, preview: String, now: Long)

    @Query("SELECT * FROM direct_messages WHERE chatId = :chatId ORDER BY createdAtMs ASC")
    fun observeDirectMessages(chatId: String): Flow<List<DirectMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDirectMessage(message: DirectMessageEntity)

    // Daily Plan / Evening Check-In Actions
    @Query("SELECT * FROM daily_actions ORDER BY scheduledForMs ASC, createdAtMs ASC")
    fun observeDailyActions(): Flow<List<DailyActionEntity>>

    @Query("SELECT * FROM daily_actions WHERE scheduledForMs <= :nowMs AND status = 'scheduled' ORDER BY scheduledForMs ASC")
    suspend fun listDueDailyActions(nowMs: Long): List<DailyActionEntity>

    @Query("SELECT * FROM daily_actions WHERE scheduledForMs >= :startMs AND scheduledForMs < :endMs ORDER BY scheduledForMs ASC")
    suspend fun listDailyActionsInRange(startMs: Long, endMs: Long): List<DailyActionEntity>

    @Query("SELECT * FROM daily_actions WHERE id = :id LIMIT 1")
    suspend fun getDailyAction(id: String): DailyActionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyAction(action: DailyActionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyActions(actions: List<DailyActionEntity>)

    @Query("UPDATE daily_actions SET status = :status, updatedAtMs = :now WHERE id = :id")
    suspend fun updateDailyActionStatus(id: String, status: String, now: Long)

    @Query("UPDATE daily_actions SET status = :status, aiResult = :aiResult, updatedAtMs = :now WHERE id = :id")
    suspend fun updateDailyActionResult(id: String, status: String, aiResult: String, now: Long)

    @Query("DELETE FROM daily_actions WHERE id = :id")
    suspend fun deleteDailyAction(id: String)

    // Story Studio Projects
    @Query("SELECT * FROM story_projects ORDER BY updatedAtMs DESC")
    fun observeStoryProjects(): Flow<List<StoryProjectEntity>>

    @Query("SELECT * FROM story_projects WHERE id = :id LIMIT 1")
    suspend fun getStoryProject(id: String): StoryProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStoryProject(project: StoryProjectEntity)

    @Query("UPDATE story_projects SET likesCount = :likesCount, viewsCount = :viewsCount, socialNotes = :socialNotes, updatedAtMs = :now WHERE id = :id")
    suspend fun updateStorySocialStats(id: String, likesCount: Int, viewsCount: Int, socialNotes: String, now: Long)

    @Query("DELETE FROM story_projects WHERE id = :id")
    suspend fun deleteStoryProject(id: String)
}

@Database(
    entities = [
        UserProfileEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        CodeModuleEntity::class,
        AutomationTaskEntity::class,
        DirectChatEntity::class,
        DirectMessageEntity::class,
        DailyActionEntity::class,
        StoryProjectEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class LocalWorkspaceDatabase : RoomDatabase() {
    abstract fun dao(): WorkspaceDao

    companion object {
        @Volatile
        private var INSTANCE: LocalWorkspaceDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_actions` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `details` TEXT NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `target` TEXT NOT NULL,
                        `scheduledTime` TEXT NOT NULL,
                        `scheduledForMs` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `aiResult` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `story_projects` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `storyPrompt` TEXT NOT NULL,
                        `style` TEXT NOT NULL,
                        `caption` TEXT NOT NULL,
                        `hashtags` TEXT NOT NULL,
                        `scenesJson` TEXT NOT NULL,
                        `videoPath` TEXT NOT NULL,
                        `videoUri` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `likesCount` INTEGER NOT NULL,
                        `viewsCount` INTEGER NOT NULL,
                        `socialNotes` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `mediaPath` TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): LocalWorkspaceDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalWorkspaceDatabase::class.java,
                    "forever_heaven_8_local.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
