package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.db.dao.MediaAndSystemDao
import com.example.data.local.db.dao.StudioDao
import com.example.data.local.db.entity.AutomationRecipeEntity
import com.example.data.local.db.entity.ClipboardUrlHistoryEntity
import com.example.data.local.db.entity.DownloadRecordEntity
import com.example.data.local.db.entity.MediaAssetEntity
import com.example.data.local.db.entity.MediaTagEntity
import com.example.data.local.db.entity.PersonalTemplateEntity
import com.example.data.local.db.entity.PlaybackProgressEntity
import com.example.data.local.db.entity.PlaylistSubscriptionEntity
import com.example.data.local.db.entity.ProjectEntity
import com.example.data.local.db.entity.TaskLogEntity
import com.example.data.local.db.entity.TeleprompterSceneEntity
import com.example.data.local.db.entity.TeleprompterScriptEntity
import com.example.data.local.db.entity.VaultItemEntity
import com.example.data.local.db.entity.VideoBookmarkEntity

@Database(
  entities = [
    ProjectEntity::class,
    PersonalTemplateEntity::class,
    AutomationRecipeEntity::class,
    DownloadRecordEntity::class,
    ClipboardUrlHistoryEntity::class,
    PlaylistSubscriptionEntity::class,
    TeleprompterScriptEntity::class,
    TeleprompterSceneEntity::class,
    MediaAssetEntity::class,
    VideoBookmarkEntity::class,
    MediaTagEntity::class,
    VaultItemEntity::class,
    TaskLogEntity::class,
    PlaybackProgressEntity::class,
  ],
  version = 4,
  exportSchema = false,
)
abstract class VidehatakDatabase : RoomDatabase() {
  abstract fun studioDao(): StudioDao

  abstract fun mediaAndSystemDao(): MediaAndSystemDao

  companion object {
    @Volatile private var instance: VidehatakDatabase? = null

    fun getInstance(context: Context): VidehatakDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                VidehatakDatabase::class.java,
                "videhatak_studio.db",
              )
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
