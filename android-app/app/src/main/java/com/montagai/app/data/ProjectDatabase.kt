package com.montagai.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.content.Context
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val aspect: String,
    val fps: Int,
    val bgColor: Long,
    val playheadMs: Long,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        fun from(project: EditorProject) = ProjectEntity(
            id = project.id,
            name = project.name,
            aspect = project.aspect.name,
            fps = project.fps,
            bgColor = project.bgColor,
            playheadMs = project.playheadMs,
            createdAt = project.createdAt,
            updatedAt = System.currentTimeMillis(),
        )
    }
}

@Entity(
    tableName = "clips",
    foreignKeys = [ForeignKey(
        entity = ProjectEntity::class,
        parentColumns = ["id"],
        childColumns = ["projectId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("projectId"), Index("startMs")],
)
data class ClipEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val type: String,
    val mediaId: String,
    val trackIndex: Int,
    val startMs: Long,
    val durationMs: Long,
    val sourceStartMs: Long,
    val text: String,
    val fontFamily: String,
    val fontSize: Int,
    val bold: Boolean,
    val textColor: Long,
    val bgColor: Long,
    val bgEnabled: Boolean,
    val strokeColor: Long,
    val x: Float,
    val y: Float,
    val rotation: Float,
    val scale: Float,
    val speed: Float,
    val volume: Float,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val filter: String,
    val animIn: String,
    val animOut: String,
    val animMs: Long,
    val shape: String,
    val drawJson: String,
    val opacity: Float,
    val transitionMs: Long,
    val keyframesJson: String,
    val createdAt: Long,
)

@Entity(
    tableName = "media_assets",
    foreignKeys = [ForeignKey(
        entity = ProjectEntity::class,
        parentColumns = ["id"],
        childColumns = ["projectId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("projectId")],
)
data class MediaEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val name: String,
    val filePath: String,
    val type: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val hasAudio: Boolean,
    val createdAt: Long,
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [ForeignKey(
        entity = ProjectEntity::class,
        parentColumns = ["id"],
        childColumns = ["projectId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("projectId")],
)
data class ChatEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val role: String,
    val content: String,
    val toolSummary: String,
    val createdAt: Long,
)

@Dao
interface MontageDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    suspend fun getAllProjects(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getProject(id: String): ProjectEntity?

    @Query("SELECT * FROM clips WHERE projectId = :projectId ORDER BY startMs ASC, trackIndex ASC")
    suspend fun getClips(projectId: String): List<ClipEntity>

    @Query("SELECT * FROM media_assets WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun getMedia(projectId: String): List<MediaEntity>

    @Query("SELECT * FROM chat_messages WHERE projectId = :projectId ORDER BY createdAt ASC")
    suspend fun getMessages(projectId: String): List<ChatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClips(clips: List<ClipEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedia(media: List<MediaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: ChatEntity)

    @Query("DELETE FROM clips WHERE projectId = :projectId")
    suspend fun clearClips(projectId: String)

    @Query("DELETE FROM media_assets WHERE projectId = :projectId")
    suspend fun clearMedia(projectId: String)

    @Query("DELETE FROM chat_messages WHERE projectId = :projectId")
    suspend fun clearMessages(projectId: String)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProject(id: String)

    @Transaction
    suspend fun saveProjectState(project: ProjectEntity, clips: List<ClipEntity>, media: List<MediaEntity>) {
        upsertProject(project)
        clearClips(project.id)
        clearMedia(project.id)
        if (clips.isNotEmpty()) upsertClips(clips)
        if (media.isNotEmpty()) upsertMedia(media)
    }
}

@Database(
    entities = [ProjectEntity::class, ClipEntity::class, MediaEntity::class, ChatEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class MontageDatabase : RoomDatabase() {
    abstract fun dao(): MontageDao

    companion object {
        @Volatile
        private var instance: MontageDatabase? = null

        fun get(context: Context): MontageDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MontageDatabase::class.java,
                    "montage_native.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
            }

        /** v2.3.0: freehand drawing overlays (drawJson) on timeline clips. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clips ADD COLUMN drawJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /** v2.2.0: shapes, text animations, opacity and audio-track detection. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clips ADD COLUMN animMs INTEGER NOT NULL DEFAULT 600")
                db.execSQL("ALTER TABLE clips ADD COLUMN shape TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE clips ADD COLUMN opacity REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE media_assets ADD COLUMN hasAudio INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}

fun ProjectEntity.toDomain(clips: List<ClipEntity>, media: List<MediaEntity>) = EditorProject(
    id = id,
    name = name,
    aspect = AspectRatio.from(aspect),
    fps = fps,
    bgColor = bgColor,
    playheadMs = playheadMs,
    createdAt = createdAt,
    updatedAt = updatedAt,
    clips = clips.map { it.toDomain() },
    media = media.map { it.toDomain() },
)

fun ClipEntity.toDomain() = TimelineClip(
    id = id,
    projectId = projectId,
    type = ClipType.from(type),
    mediaId = mediaId,
    trackIndex = trackIndex,
    startMs = startMs,
    durationMs = durationMs,
    sourceStartMs = sourceStartMs,
    text = text,
    fontFamily = fontFamily,
    fontSize = fontSize,
    bold = bold,
    textColor = textColor,
    bgColor = bgColor,
    bgEnabled = bgEnabled,
    strokeColor = strokeColor,
    x = x,
    y = y,
    rotation = rotation,
    scale = scale,
    speed = speed,
    volume = volume,
    fadeInMs = fadeInMs,
    fadeOutMs = fadeOutMs,
    filter = FilterPreset.from(filter),
    animIn = animIn,
    animOut = animOut,
    animMs = animMs,
    shape = shape,
    drawJson = drawJson,
    opacity = opacity,
    transitionMs = transitionMs,
    keyframesJson = keyframesJson,
    createdAt = createdAt,
)

fun TimelineClip.toEntity() = ClipEntity(
    id = id,
    projectId = projectId,
    type = type.serialized,
    mediaId = mediaId,
    trackIndex = trackIndex,
    startMs = startMs,
    durationMs = durationMs,
    sourceStartMs = sourceStartMs,
    text = text,
    fontFamily = fontFamily,
    fontSize = fontSize,
    bold = bold,
    textColor = textColor,
    bgColor = bgColor,
    bgEnabled = bgEnabled,
    strokeColor = strokeColor,
    x = x,
    y = y,
    rotation = rotation,
    scale = scale,
    speed = speed,
    volume = volume,
    fadeInMs = fadeInMs,
    fadeOutMs = fadeOutMs,
    filter = filter.name,
    animIn = animIn,
    animOut = animOut,
    animMs = animMs,
    shape = shape,
    drawJson = drawJson,
    opacity = opacity,
    transitionMs = transitionMs,
    keyframesJson = keyframesJson,
    createdAt = createdAt,
)

fun MediaEntity.toDomain() = MediaAsset(
    id = id,
    projectId = projectId,
    name = name,
    filePath = filePath,
    type = ClipType.from(type),
    durationMs = durationMs,
    width = width,
    height = height,
    sizeBytes = sizeBytes,
    hasAudio = hasAudio,
    createdAt = createdAt,
)

fun MediaAsset.toEntity() = MediaEntity(
    id = id,
    projectId = projectId,
    name = name,
    filePath = filePath,
    type = type.serialized,
    durationMs = durationMs,
    width = width,
    height = height,
    sizeBytes = sizeBytes,
    hasAudio = hasAudio,
    createdAt = createdAt,
)
