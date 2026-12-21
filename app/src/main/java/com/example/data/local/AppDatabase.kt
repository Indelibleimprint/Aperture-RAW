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
import com.example.data.model.EditRecipe
import com.example.data.model.ExifMetadata
import com.example.data.model.PhotoItem
import com.example.data.model.PhotoSourceType
import com.example.data.model.PresetDefinition
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "photos")
data class PhotoEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceType: String,
    val drawableName: String?,
    val uriString: String?,
    val isRaw: Boolean,
    val formatLabel: String,
    val isStarred: Boolean,
    val width: Int,
    val height: Int,
    val addedAt: Long,
    val updatedAt: Long,
    val recipeJson: String,
    val exifJson: String,
)

@Entity(tableName = "custom_presets")
data class CustomPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val recipeJson: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos ORDER BY addedAt DESC")
    fun observeAllPhotos(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE id = :id LIMIT 1")
    suspend fun getPhotoById(id: String): PhotoEntity?

    @Query("SELECT COUNT(*) FROM photos")
    suspend fun countPhotos(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhoto(photo: PhotoEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(photos: List<PhotoEntity>)

    @Query("UPDATE photos SET recipeJson = :recipeJson, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateRecipe(id: String, recipeJson: String, updatedAt: Long)

    @Query("UPDATE photos SET isStarred = :starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStarred(id: String, starred: Boolean, updatedAt: Long)

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun deletePhotoById(id: String)

    @Query("DELETE FROM photos WHERE sourceType = 'SAMPLE'")
    suspend fun deleteSamplePhotos()
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM custom_presets ORDER BY createdAt DESC")
    fun observeCustomPresets(): Flow<List<CustomPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreset(preset: CustomPresetEntity)

    @Query("DELETE FROM custom_presets WHERE id = :id")
    suspend fun deletePresetById(id: String)
}

@Database(
    entities = [PhotoEntity::class, CustomPresetEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao
    abstract fun presetDao(): PresetDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aperture_raw.db",
                ).fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}

object RecipeJsonCodec {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val recipeAdapter = moshi.adapter(EditRecipe::class.java)
    private val exifAdapter = moshi.adapter(ExifMetadata::class.java)

    fun encodeRecipe(recipe: EditRecipe): String = recipeAdapter.toJson(recipe)

    fun decodeRecipe(json: String): EditRecipe =
        runCatching { recipeAdapter.fromJson(json) }.getOrNull() ?: EditRecipe()

    fun encodeExif(exif: ExifMetadata): String = exifAdapter.toJson(exif)

    fun decodeExif(json: String): ExifMetadata =
        runCatching { exifAdapter.fromJson(json) }.getOrNull() ?: ExifMetadata()
}

class PhotoRepository(
    private val photoDao: PhotoDao,
    private val presetDao: PresetDao,
) {
    val photos: Flow<List<PhotoItem>> = photoDao.observeAllPhotos().map { list ->
        list.map { it.toDomain() }
    }

    val customPresets: Flow<List<PresetDefinition>> = presetDao.observeCustomPresets().map { list ->
        list.map {
            PresetDefinition(
                id = it.id,
                name = it.name,
                category = it.category,
                isCustom = true,
                recipe = RecipeJsonCodec.decodeRecipe(it.recipeJson),
            )
        }
    }

    suspend fun purgeLegacySamplePhotos() {
        photoDao.deleteSamplePhotos()
    }

    suspend fun savePhoto(photo: PhotoItem) {
        photoDao.upsertPhoto(photo.toEntity())
    }

    suspend fun saveRecipe(photoId: String, recipe: EditRecipe) {
        photoDao.updateRecipe(
            id = photoId,
            recipeJson = RecipeJsonCodec.encodeRecipe(recipe),
            updatedAt = System.currentTimeMillis(),
        )
    }

    suspend fun toggleStarred(photoId: String, starred: Boolean) {
        photoDao.updateStarred(photoId, starred, System.currentTimeMillis())
    }

    suspend fun deletePhoto(photoId: String) {
        photoDao.deletePhotoById(photoId)
    }

    suspend fun saveCustomPreset(preset: PresetDefinition) {
        presetDao.upsertPreset(
            CustomPresetEntity(
                id = preset.id,
                name = preset.name,
                category = preset.category,
                recipeJson = RecipeJsonCodec.encodeRecipe(preset.recipe),
            ),
        )
    }

    suspend fun deleteCustomPreset(id: String) {
        presetDao.deletePresetById(id)
    }

    private fun PhotoEntity.toDomain(): PhotoItem = PhotoItem(
        id = id,
        title = title,
        sourceType = runCatching { PhotoSourceType.valueOf(sourceType) }
            .getOrDefault(PhotoSourceType.SAMPLE),
        drawableName = drawableName,
        uriString = uriString,
        isRaw = isRaw,
        formatLabel = formatLabel,
        isStarred = isStarred,
        width = width,
        height = height,
        addedAt = addedAt,
        updatedAt = updatedAt,
        recipe = RecipeJsonCodec.decodeRecipe(recipeJson),
        exif = RecipeJsonCodec.decodeExif(exifJson),
    )

    private fun PhotoItem.toEntity(): PhotoEntity = PhotoEntity(
        id = id,
        title = title,
        sourceType = sourceType.name,
        drawableName = drawableName,
        uriString = uriString,
        isRaw = isRaw,
        formatLabel = formatLabel,
        isStarred = isStarred,
        width = width,
        height = height,
        addedAt = addedAt,
        updatedAt = updatedAt,
        recipeJson = RecipeJsonCodec.encodeRecipe(recipe),
        exifJson = RecipeJsonCodec.encodeExif(exif),
    )
}
