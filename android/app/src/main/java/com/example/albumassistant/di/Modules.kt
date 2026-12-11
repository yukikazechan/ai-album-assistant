package com.example.albumassistant.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.albumassistant.data.api.AlbumApiService
import com.example.albumassistant.data.repository.DataStoreManager
import com.example.albumassistant.ui.screens.settings.AppConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import com.example.albumassistant.data.local.AppDatabase
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 网络模块 - 提供 Retrofit 和 OkHttp
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
        if (com.example.albumassistant.BuildConfig.DEBUG) {
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }
    
    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        @ApplicationContext context: Context
    ): Retrofit {
        // 从 DataStore 读取服务器 URL（默认值）
        val baseUrl = "http://localhost:8000/"
        
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }
    
    @Provides
    @Singleton
    fun provideAlbumApiService(retrofit: Retrofit): AlbumApiService {
        return retrofit.create(AlbumApiService::class.java)
    }
}

/**
 * 数据模块 - 提供 DataStore
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    
    @Provides
    @Singleton
    fun provideDataStoreManager(
        @ApplicationContext context: Context
    ): DataStoreManager {
        return DataStoreManagerImpl(context.dataStore)
    }
}

/**
 * 数据库模块 - 提供 Room Database
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    
    @Provides
    @Singleton
    fun provideAppDatabase(
        @ApplicationContext context: Context
    ): AppDatabase {
        return AppDatabase.getInstance(context)
    }
}

/**
 * DataStore 管理器实现
 */
class DataStoreManagerImpl(
    private val dataStore: DataStore<Preferences>
) : DataStoreManager {
    
    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val MODEL_BASE_URL = stringPreferencesKey("model_base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val BATCH_SIZE = intPreferencesKey("batch_size")
        val CONCURRENCY = intPreferencesKey("concurrency")
        val THUMB_SIZE = intPreferencesKey("thumb_size")
        val SKIP_PROCESSED = booleanPreferencesKey("skip_processed")
        val FAST_MODE = booleanPreferencesKey("fast_mode")
        val TASK_MODE = stringPreferencesKey("task_mode")
        val BLUR_NSFW = booleanPreferencesKey("blur_nsfw")
        val NSFW_THRESHOLD = floatPreferencesKey("nsfw_threshold")
        val ALBUMS_ROOT = stringPreferencesKey("albums_root")
        val SOURCE_MODE = stringPreferencesKey("source_mode")
        val ALIST_URL = stringPreferencesKey("alist_url")
        val ALIST_USERNAME = stringPreferencesKey("alist_username")
        val ALIST_PASSWORD = stringPreferencesKey("alist_password")
        val ALIST_TOKEN = stringPreferencesKey("alist_token")
        val CUSTOM_PROMPT = stringPreferencesKey("custom_prompt")
        val OUTPUT_ALBUMS = booleanPreferencesKey("output_albums")
        val SUBCATEGORY_DEPTH = intPreferencesKey("subcategory_depth")
        val MOVE_MODE = stringPreferencesKey("move_mode")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val ROOT_ENABLED = booleanPreferencesKey("root_enabled")
        val ENABLE_RENAME_BY_RULES = booleanPreferencesKey("enable_rename_by_rules")
        val RENAME_INCLUDE_CATEGORY = booleanPreferencesKey("rename_include_category")
        val RENAME_INCLUDE_SUBCATEGORY = booleanPreferencesKey("rename_include_subcategory")
        val RENAME_INCLUDE_TAGS = booleanPreferencesKey("rename_include_tags")
        val RENAME_INCLUDE_NSFW = booleanPreferencesKey("rename_include_nsfw")
        val RENAME_INCLUDE_TIME = booleanPreferencesKey("rename_include_time")
        val RENAME_INCLUDE_RESOLUTION = booleanPreferencesKey("rename_include_resolution")
        val RENAME_ORDER = stringPreferencesKey("rename_order")
        val RENAME_SUBCATEGORY_LEVELS = intPreferencesKey("rename_subcategory_levels")
        val RENAME_TAGS_MAX_COUNT = intPreferencesKey("rename_tags_max_count")
        val RENAME_PHANTOM_TAG_SOURCE = stringPreferencesKey("rename_phantom_tag_source")
        
        // API Profiles
        val API_PROFILES = stringPreferencesKey("api_profiles")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val PROVIDER = stringPreferencesKey("provider")
        val AI_RUN_MODE = stringPreferencesKey("ai_run_mode")
        val ENABLE_TWO_STAGE_ROUTING = booleanPreferencesKey("enable_two_stage_routing")
        val TWO_STAGE_STRATEGY = stringPreferencesKey("two_stage_strategy")
        val DECISION_PROFILE_ID = stringPreferencesKey("decision_profile_id")
        val DETAIL_CATEGORIES = stringSetPreferencesKey("detail_categories")
        val ACTIVE_ONNX_PACKAGE_ID = stringPreferencesKey("active_onnx_package_id")
        val ENABLE_LOCAL_ONNX_PRESCREEN = booleanPreferencesKey("enable_local_onnx_prescreen")
        val ONNX_TAG_RULES_JSON = stringPreferencesKey("onnx_tag_rules_json")
        val LOCAL_OFFLINE_ENGINE = stringPreferencesKey("local_offline_engine")
        val ACTIVE_MNN_PACKAGE_ID = stringPreferencesKey("active_mnn_package_id")
        val MNN_BACKEND = stringPreferencesKey("mnn_backend")
        val MNN_IMAGE_SIZE = intPreferencesKey("mnn_image_size")
        val ENABLE_TAXONOMY_NORMALIZATION = booleanPreferencesKey("enable_taxonomy_normalization")
        
        // Display
        val ENABLE_SEARCH_POSTER = booleanPreferencesKey("enable_search_poster")
        val ENABLE_SLIDESHOW = booleanPreferencesKey("enable_slideshow")
        val SLIDESHOW_INTERVAL = longPreferencesKey("slideshow_interval")
        val VIEWER_BACKGROUND = stringPreferencesKey("viewer_background")
        val THEME_PALETTE = stringPreferencesKey("theme_palette")
        val TILE_STREAM_DENSITY = stringPreferencesKey("tile_stream_density")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val POSTER_HIDE_NSFW = booleanPreferencesKey("poster_hide_nsfw")
        val POSTER_INCLUDE_ALIST = booleanPreferencesKey("poster_include_alist")
        val AI_BACKGROUND = stringPreferencesKey("ai_background")
        val TIMEOUT_SECONDS = intPreferencesKey("timeout_seconds")
        val MAX_RETRIES = intPreferencesKey("max_retries")
        val ENABLE_PHANTOM_TANK_DETECTION = booleanPreferencesKey("enable_phantom_tank_detection")
        val GIF_SAMPLE_FPS = floatPreferencesKey("gif_sample_fps")
        val VIDEO_SAMPLE_FRAMES = intPreferencesKey("video_sample_frames")
        val VIDEO_SAMPLE_STRATEGY = stringPreferencesKey("video_sample_strategy")
        
        // Version Tracking
        val LAST_RUN_VERSION_CODE = intPreferencesKey("last_run_version_code")
        
        // Favorite Folders
        val FAVORITE_FOLDERS = stringSetPreferencesKey("favorite_folders")
        val FAVORITE_IMAGES = stringSetPreferencesKey("favorite_images")
        val GALLERY_SORT_BY = stringPreferencesKey("gallery_sort_by")
        val GALLERY_SORT_ORDER = stringPreferencesKey("gallery_sort_order")
    }
    
    private val gson = com.google.gson.Gson()
    
    override suspend fun loadConfig(): AppConfig {
        return dataStore.data.map { prefs ->
            val profilesJson = prefs[Keys.API_PROFILES] ?: "[]"
            val type = object : com.google.gson.reflect.TypeToken<List<com.example.albumassistant.data.model.ApiProfile>>() {}.type
            val apiProfiles: List<com.example.albumassistant.data.model.ApiProfile> = try {
                gson.fromJson(profilesJson, type) ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            
            AppConfig(
                serverUrl = prefs[Keys.SERVER_URL] ?: "http://localhost:8000",
                modelBaseUrl = prefs[Keys.MODEL_BASE_URL] ?: "https://api.openai.com/v1",
                apiKey = prefs[Keys.API_KEY] ?: "",
                modelName = prefs[Keys.MODEL_NAME] ?: "gpt-4o",
                
                provider = prefs[Keys.PROVIDER] ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI,
                aiRunMode = prefs[Keys.AI_RUN_MODE]?.takeIf { it.isNotBlank() } ?: run {
                    val p = prefs[Keys.PROVIDER] ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI
                    val twoStage = prefs[Keys.ENABLE_TWO_STAGE_ROUTING] ?: false
                    when {
                        com.example.albumassistant.data.model.ApiProfile.isLocalOfflineProvider(p) ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX
                        com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(p) ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION
                        twoStage ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_TWO_STAGE
                        else ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LLM
                    }
                },
                apiProfiles = apiProfiles,
                activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID],
                enableTwoStageRouting = prefs[Keys.ENABLE_TWO_STAGE_ROUTING] ?: false,
                twoStageStrategy = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(prefs[Keys.TWO_STAGE_STRATEGY]),
                decisionProfileId = prefs[Keys.DECISION_PROFILE_ID]?.takeIf { it.isNotBlank() },
                detailCategories = prefs[Keys.DETAIL_CATEGORIES]
                    ?: com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
                activeOnnxPackageId = prefs[Keys.ACTIVE_ONNX_PACKAGE_ID]?.takeIf { it.isNotBlank() },
                enableLocalOnnxPreScreen = prefs[Keys.ENABLE_LOCAL_ONNX_PRESCREEN] ?: false,
                onnxTagRules = runCatching {
                    val json = prefs[Keys.ONNX_TAG_RULES_JSON]
                    if (json.isNullOrBlank()) com.example.albumassistant.data.service.OnnxTagRulesConfig()
                    else gson.fromJson(json, com.example.albumassistant.data.service.OnnxTagRulesConfig::class.java)
                        ?: com.example.albumassistant.data.service.OnnxTagRulesConfig()
                }.getOrElse { com.example.albumassistant.data.service.OnnxTagRulesConfig() },
                localOfflineEngine = prefs[Keys.LOCAL_OFFLINE_ENGINE]?.takeIf { it.isNotBlank() }
                    ?: com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX,
                activeMnnPackageId = prefs[Keys.ACTIVE_MNN_PACKAGE_ID]?.takeIf { it.isNotBlank() },
                mnnBackend = prefs[Keys.MNN_BACKEND]?.takeIf { it.isNotBlank() }
                    ?: com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_CPU,
                mnnImageSize = (prefs[Keys.MNN_IMAGE_SIZE] ?: 448).coerceIn(336, 672),
                enableTaxonomyNormalization = prefs[Keys.ENABLE_TAXONOMY_NORMALIZATION] ?: true,
                
                batchSize = prefs[Keys.BATCH_SIZE] ?: 16,
                concurrency = prefs[Keys.CONCURRENCY] ?: 3,
                thumbSize = prefs[Keys.THUMB_SIZE] ?: 768,
                skipProcessed = prefs[Keys.SKIP_PROCESSED] ?: true,
                fastMode = prefs[Keys.FAST_MODE] ?: false,
                taskMode = prefs[Keys.TASK_MODE] ?: "full",
                blurNsfw = prefs[Keys.BLUR_NSFW] ?: true,
                nsfwThreshold = prefs[Keys.NSFW_THRESHOLD] ?: 0.7f,
                subcategoryDepth = prefs[Keys.SUBCATEGORY_DEPTH] ?: 1,
                albumsRoot = prefs[Keys.ALBUMS_ROOT] ?: "",
                outputAlbums = prefs[Keys.OUTPUT_ALBUMS] ?: false,
                moveMode = prefs[Keys.MOVE_MODE] ?: "copy",
                viewMode = prefs[Keys.VIEW_MODE] ?: "timeline",
                enableRenameByRules = prefs[Keys.ENABLE_RENAME_BY_RULES] ?: false,
                renameIncludeCategory = prefs[Keys.RENAME_INCLUDE_CATEGORY] ?: true,
                renameIncludeSubcategory = prefs[Keys.RENAME_INCLUDE_SUBCATEGORY] ?: false,
                renameIncludeTags = prefs[Keys.RENAME_INCLUDE_TAGS] ?: true,
                renameIncludeResolution = prefs[Keys.RENAME_INCLUDE_RESOLUTION] ?: false,
                renameIncludeNsfw = prefs[Keys.RENAME_INCLUDE_NSFW] ?: true,
                renameIncludeTime = prefs[Keys.RENAME_INCLUDE_TIME] ?: true,
                renameSubcategoryLevels = (prefs[Keys.RENAME_SUBCATEGORY_LEVELS] ?: 1).coerceIn(1, 3),
                renameTagsMaxCount = (prefs[Keys.RENAME_TAGS_MAX_COUNT] ?: 3).coerceIn(1, 12),
                renameOrder = try {
                    val json = prefs[Keys.RENAME_ORDER] ?: ""
                    if (json.isBlank()) listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                    else gson.fromJson(json, object : com.google.gson.reflect.TypeToken<List<String>>() {}.type)
                        ?: listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                } catch (_: Exception) {
                    listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                },
                renamePhantomTagSource = prefs[Keys.RENAME_PHANTOM_TAG_SOURCE] ?: "white",
                sourceMode = prefs[Keys.SOURCE_MODE] ?: "local",
                alistUrl = prefs[Keys.ALIST_URL] ?: "",
                alistUsername = prefs[Keys.ALIST_USERNAME] ?: "",
                alistPassword = prefs[Keys.ALIST_PASSWORD] ?: "",
                alistToken = prefs[Keys.ALIST_TOKEN] ?: "",
                customPrompt = prefs[Keys.CUSTOM_PROMPT] ?: "",
                rootEnabled = prefs[Keys.ROOT_ENABLED] ?: false,
                enableSearchPoster = prefs[Keys.ENABLE_SEARCH_POSTER] ?: true,
                enableSlideshow = prefs[Keys.ENABLE_SLIDESHOW] ?: true,
                slideshowInterval = prefs[Keys.SLIDESHOW_INTERVAL] ?: 5000L,
                viewerBackground = prefs[Keys.VIEWER_BACKGROUND] ?: "white",
                themePalette = prefs[Keys.THEME_PALETTE] ?: "sky",
                tileStreamDensity = prefs[Keys.TILE_STREAM_DENSITY] ?: "auto",
                appLanguage = prefs[Keys.APP_LANGUAGE] ?: "system",
                posterHideNsfw = prefs[Keys.POSTER_HIDE_NSFW] ?: true,
                posterIncludeAlist = prefs[Keys.POSTER_INCLUDE_ALIST] ?: false,
                aiBackground = prefs[Keys.AI_BACKGROUND] ?: "white",
                timeoutSeconds = prefs[Keys.TIMEOUT_SECONDS] ?: 120,
                maxRetries = prefs[Keys.MAX_RETRIES] ?: 2,
                enablePhantomTankDetection = prefs[Keys.ENABLE_PHANTOM_TANK_DETECTION] ?: false,
                gifSampleFps = (prefs[Keys.GIF_SAMPLE_FPS] ?: 2f).coerceIn(0.5f, 12f),
                videoSampleFrames = com.example.albumassistant.data.service.VideoMediaHelper.normalizeFrameCount(prefs[Keys.VIDEO_SAMPLE_FRAMES] ?: 4),
                videoSampleStrategy = com.example.albumassistant.data.service.VideoMediaHelper.normalizeStrategy(prefs[Keys.VIDEO_SAMPLE_STRATEGY]),
                lastRunVersionCode = prefs[Keys.LAST_RUN_VERSION_CODE] ?: 0,
                favoriteFolders = prefs[Keys.FAVORITE_FOLDERS] ?: emptySet(),
                favoriteImages = prefs[Keys.FAVORITE_IMAGES] ?: emptySet(),
                gallerySortBy = prefs[Keys.GALLERY_SORT_BY] ?: "name",
                gallerySortOrder = prefs[Keys.GALLERY_SORT_ORDER] ?: "asc"
            )
        }.first()
    }
    
    override suspend fun saveConfig(config: AppConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = config.serverUrl
            prefs[Keys.MODEL_BASE_URL] = config.modelBaseUrl
            prefs[Keys.API_KEY] = config.apiKey
            prefs[Keys.MODEL_NAME] = config.modelName
            
            prefs[Keys.PROVIDER] = config.provider
            prefs[Keys.AI_RUN_MODE] = config.aiRunMode
            prefs[Keys.ACTIVE_PROFILE_ID] = config.activeProfileId ?: ""
            prefs[Keys.API_PROFILES] = gson.toJson(config.apiProfiles)
            prefs[Keys.ENABLE_TWO_STAGE_ROUTING] = config.enableTwoStageRouting
            prefs[Keys.TWO_STAGE_STRATEGY] = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(config.twoStageStrategy)
            prefs[Keys.DECISION_PROFILE_ID] = config.decisionProfileId ?: ""
            prefs[Keys.DETAIL_CATEGORIES] = config.detailCategories
            prefs[Keys.ACTIVE_ONNX_PACKAGE_ID] = config.activeOnnxPackageId ?: ""
            prefs[Keys.ENABLE_LOCAL_ONNX_PRESCREEN] = config.enableLocalOnnxPreScreen
            prefs[Keys.ONNX_TAG_RULES_JSON] = gson.toJson(config.onnxTagRules)
            prefs[Keys.LOCAL_OFFLINE_ENGINE] = config.localOfflineEngine
            prefs[Keys.ACTIVE_MNN_PACKAGE_ID] = config.activeMnnPackageId ?: ""
            prefs[Keys.MNN_BACKEND] = config.mnnBackend
            prefs[Keys.MNN_IMAGE_SIZE] = config.mnnImageSize
            prefs[Keys.ENABLE_TAXONOMY_NORMALIZATION] = config.enableTaxonomyNormalization
            
            prefs[Keys.BATCH_SIZE] = config.batchSize
            prefs[Keys.CONCURRENCY] = config.concurrency
            prefs[Keys.THUMB_SIZE] = config.thumbSize
            prefs[Keys.SKIP_PROCESSED] = config.skipProcessed
            prefs[Keys.FAST_MODE] = config.fastMode
            prefs[Keys.TASK_MODE] = config.taskMode
            prefs[Keys.BLUR_NSFW] = config.blurNsfw
            prefs[Keys.NSFW_THRESHOLD] = config.nsfwThreshold
            prefs[Keys.SUBCATEGORY_DEPTH] = config.subcategoryDepth
            prefs[Keys.ALBUMS_ROOT] = config.albumsRoot
            prefs[Keys.OUTPUT_ALBUMS] = config.outputAlbums
            prefs[Keys.MOVE_MODE] = config.moveMode
            prefs[Keys.VIEW_MODE] = config.viewMode
            prefs[Keys.ENABLE_RENAME_BY_RULES] = config.enableRenameByRules
            prefs[Keys.RENAME_INCLUDE_CATEGORY] = config.renameIncludeCategory
            prefs[Keys.RENAME_INCLUDE_SUBCATEGORY] = config.renameIncludeSubcategory
            prefs[Keys.RENAME_INCLUDE_TAGS] = config.renameIncludeTags
            prefs[Keys.RENAME_INCLUDE_NSFW] = config.renameIncludeNsfw
            prefs[Keys.RENAME_INCLUDE_TIME] = config.renameIncludeTime
            prefs[Keys.RENAME_INCLUDE_RESOLUTION] = config.renameIncludeResolution
            prefs[Keys.RENAME_ORDER] = gson.toJson(config.renameOrder)
            prefs[Keys.RENAME_SUBCATEGORY_LEVELS] = config.renameSubcategoryLevels.coerceIn(1, 3)
            prefs[Keys.RENAME_TAGS_MAX_COUNT] = config.renameTagsMaxCount.coerceIn(1, 12)
            prefs[Keys.RENAME_PHANTOM_TAG_SOURCE] = if (config.renamePhantomTagSource == "black") "black" else "white"
            prefs[Keys.SOURCE_MODE] = config.sourceMode
            prefs[Keys.ALIST_URL] = config.alistUrl
            prefs[Keys.ALIST_USERNAME] = config.alistUsername
            prefs[Keys.ALIST_PASSWORD] = config.alistPassword
            prefs[Keys.ALIST_TOKEN] = config.alistToken
            prefs[Keys.CUSTOM_PROMPT] = config.customPrompt
            prefs[Keys.ROOT_ENABLED] = config.rootEnabled
            prefs[Keys.ENABLE_SEARCH_POSTER] = config.enableSearchPoster
            prefs[Keys.ENABLE_SLIDESHOW] = config.enableSlideshow
            prefs[Keys.SLIDESHOW_INTERVAL] = config.slideshowInterval
            prefs[Keys.VIEWER_BACKGROUND] = config.viewerBackground
            prefs[Keys.THEME_PALETTE] = config.themePalette
            prefs[Keys.TILE_STREAM_DENSITY] = config.tileStreamDensity
            prefs[Keys.APP_LANGUAGE] = config.appLanguage
            prefs[Keys.POSTER_HIDE_NSFW] = config.posterHideNsfw
            prefs[Keys.POSTER_INCLUDE_ALIST] = config.posterIncludeAlist
            prefs[Keys.AI_BACKGROUND] = config.aiBackground
            prefs[Keys.TIMEOUT_SECONDS] = config.timeoutSeconds
            prefs[Keys.MAX_RETRIES] = config.maxRetries
            prefs[Keys.ENABLE_PHANTOM_TANK_DETECTION] = config.enablePhantomTankDetection
            prefs[Keys.GIF_SAMPLE_FPS] = config.gifSampleFps.coerceIn(0.5f, 12f)
            prefs[Keys.VIDEO_SAMPLE_FRAMES] = com.example.albumassistant.data.service.VideoMediaHelper.normalizeFrameCount(config.videoSampleFrames)
            prefs[Keys.VIDEO_SAMPLE_STRATEGY] = com.example.albumassistant.data.service.VideoMediaHelper.normalizeStrategy(config.videoSampleStrategy)
            
            prefs[Keys.LAST_RUN_VERSION_CODE] = config.lastRunVersionCode
            prefs[Keys.FAVORITE_FOLDERS] = config.favoriteFolders
            prefs[Keys.FAVORITE_IMAGES] = config.favoriteImages
            prefs[Keys.GALLERY_SORT_BY] = config.gallerySortBy
            prefs[Keys.GALLERY_SORT_ORDER] = config.gallerySortOrder
        }
    }
    override fun getConfigFlow(): kotlinx.coroutines.flow.Flow<AppConfig> {
        return dataStore.data.map { prefs ->
            AppConfig(
                serverUrl = prefs[Keys.SERVER_URL] ?: "http://localhost:8000",
                modelBaseUrl = prefs[Keys.MODEL_BASE_URL] ?: "https://api.openai.com/v1",
                apiKey = prefs[Keys.API_KEY] ?: "",
                modelName = prefs[Keys.MODEL_NAME] ?: "gpt-4o",
                
                provider = prefs[Keys.PROVIDER] ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI,
                aiRunMode = prefs[Keys.AI_RUN_MODE]?.takeIf { it.isNotBlank() } ?: run {
                    val p = prefs[Keys.PROVIDER] ?: com.example.albumassistant.data.model.ApiProfile.PROVIDER_OPENAI
                    val twoStage = prefs[Keys.ENABLE_TWO_STAGE_ROUTING] ?: false
                    when {
                        com.example.albumassistant.data.model.ApiProfile.isLocalOfflineProvider(p) ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LOCAL_ONNX
                        com.example.albumassistant.data.model.ApiProfile.isDecisionProvider(p) ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_DECISION
                        twoStage ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_TWO_STAGE
                        else ->
                            com.example.albumassistant.data.model.ApiProfile.AI_RUN_MODE_LLM
                    }
                },
                apiProfiles = try {
                    val profilesJson = prefs[Keys.API_PROFILES] ?: "[]"
                    val type = object : com.google.gson.reflect.TypeToken<List<com.example.albumassistant.data.model.ApiProfile>>() {}.type
                    gson.fromJson(profilesJson, type) ?: emptyList()
                } catch (e: Exception) {
                    emptyList()
                },
                activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID],
                enableTwoStageRouting = prefs[Keys.ENABLE_TWO_STAGE_ROUTING] ?: false,
                twoStageStrategy = com.example.albumassistant.data.service.TwoStageFusionHelper.normalizeStrategy(prefs[Keys.TWO_STAGE_STRATEGY]),
                decisionProfileId = prefs[Keys.DECISION_PROFILE_ID]?.takeIf { it.isNotBlank() },
                detailCategories = prefs[Keys.DETAIL_CATEGORIES]
                    ?: com.example.albumassistant.data.service.DecisionModelCodec.DEFAULT_DETAIL_CATEGORIES,
                activeOnnxPackageId = prefs[Keys.ACTIVE_ONNX_PACKAGE_ID]?.takeIf { it.isNotBlank() },
                enableLocalOnnxPreScreen = prefs[Keys.ENABLE_LOCAL_ONNX_PRESCREEN] ?: false,
                onnxTagRules = runCatching {
                    val json = prefs[Keys.ONNX_TAG_RULES_JSON]
                    if (json.isNullOrBlank()) com.example.albumassistant.data.service.OnnxTagRulesConfig()
                    else gson.fromJson(json, com.example.albumassistant.data.service.OnnxTagRulesConfig::class.java)
                        ?: com.example.albumassistant.data.service.OnnxTagRulesConfig()
                }.getOrElse { com.example.albumassistant.data.service.OnnxTagRulesConfig() },
                localOfflineEngine = prefs[Keys.LOCAL_OFFLINE_ENGINE]?.takeIf { it.isNotBlank() }
                    ?: com.example.albumassistant.data.model.ApiProfile.LOCAL_ENGINE_ONNX,
                activeMnnPackageId = prefs[Keys.ACTIVE_MNN_PACKAGE_ID]?.takeIf { it.isNotBlank() },
                mnnBackend = prefs[Keys.MNN_BACKEND]?.takeIf { it.isNotBlank() }
                    ?: com.example.albumassistant.data.service.LocalMnnVlmService.BACKEND_CPU,
                mnnImageSize = (prefs[Keys.MNN_IMAGE_SIZE] ?: 448).coerceIn(336, 672),
                enableTaxonomyNormalization = prefs[Keys.ENABLE_TAXONOMY_NORMALIZATION] ?: true,
                
                batchSize = prefs[Keys.BATCH_SIZE] ?: 16,
                concurrency = prefs[Keys.CONCURRENCY] ?: 3,
                thumbSize = prefs[Keys.THUMB_SIZE] ?: 768,
                skipProcessed = prefs[Keys.SKIP_PROCESSED] ?: true,
                fastMode = prefs[Keys.FAST_MODE] ?: false,
                taskMode = prefs[Keys.TASK_MODE] ?: "full",
                blurNsfw = prefs[Keys.BLUR_NSFW] ?: true,
                nsfwThreshold = prefs[Keys.NSFW_THRESHOLD] ?: 0.7f,
                subcategoryDepth = prefs[Keys.SUBCATEGORY_DEPTH] ?: 1,
                albumsRoot = prefs[Keys.ALBUMS_ROOT] ?: "",
                outputAlbums = prefs[Keys.OUTPUT_ALBUMS] ?: false,
                moveMode = prefs[Keys.MOVE_MODE] ?: "copy",
                viewMode = prefs[Keys.VIEW_MODE] ?: "timeline",
                enableRenameByRules = prefs[Keys.ENABLE_RENAME_BY_RULES] ?: false,
                renameIncludeCategory = prefs[Keys.RENAME_INCLUDE_CATEGORY] ?: true,
                renameIncludeSubcategory = prefs[Keys.RENAME_INCLUDE_SUBCATEGORY] ?: false,
                renameIncludeTags = prefs[Keys.RENAME_INCLUDE_TAGS] ?: true,
                renameIncludeResolution = prefs[Keys.RENAME_INCLUDE_RESOLUTION] ?: false,
                renameIncludeNsfw = prefs[Keys.RENAME_INCLUDE_NSFW] ?: true,
                renameIncludeTime = prefs[Keys.RENAME_INCLUDE_TIME] ?: true,
                renameSubcategoryLevels = (prefs[Keys.RENAME_SUBCATEGORY_LEVELS] ?: 1).coerceIn(1, 3),
                renameTagsMaxCount = (prefs[Keys.RENAME_TAGS_MAX_COUNT] ?: 3).coerceIn(1, 12),
                renameOrder = try {
                    val json = prefs[Keys.RENAME_ORDER] ?: ""
                    if (json.isBlank()) listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                    else gson.fromJson(json, object : com.google.gson.reflect.TypeToken<List<String>>() {}.type)
                        ?: listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                } catch (_: Exception) {
                    listOf("category", "subcategory", "tags", "resolution", "nsfw", "time")
                },
                renamePhantomTagSource = prefs[Keys.RENAME_PHANTOM_TAG_SOURCE] ?: "white",
                sourceMode = prefs[Keys.SOURCE_MODE] ?: "local",
                alistUrl = prefs[Keys.ALIST_URL] ?: "",
                alistUsername = prefs[Keys.ALIST_USERNAME] ?: "",
                alistPassword = prefs[Keys.ALIST_PASSWORD] ?: "",
                alistToken = prefs[Keys.ALIST_TOKEN] ?: "",
                customPrompt = prefs[Keys.CUSTOM_PROMPT] ?: "",
                rootEnabled = prefs[Keys.ROOT_ENABLED] ?: false,
                enableSearchPoster = prefs[Keys.ENABLE_SEARCH_POSTER] ?: true,
                enableSlideshow = prefs[Keys.ENABLE_SLIDESHOW] ?: true,
                slideshowInterval = prefs[Keys.SLIDESHOW_INTERVAL] ?: 5000L,
                viewerBackground = prefs[Keys.VIEWER_BACKGROUND] ?: "white",
                themePalette = prefs[Keys.THEME_PALETTE] ?: "sky",
                tileStreamDensity = prefs[Keys.TILE_STREAM_DENSITY] ?: "auto",
                appLanguage = prefs[Keys.APP_LANGUAGE] ?: "system",
                posterHideNsfw = prefs[Keys.POSTER_HIDE_NSFW] ?: true,
                posterIncludeAlist = prefs[Keys.POSTER_INCLUDE_ALIST] ?: false,
                aiBackground = prefs[Keys.AI_BACKGROUND] ?: "white",
                timeoutSeconds = prefs[Keys.TIMEOUT_SECONDS] ?: 120,
                maxRetries = prefs[Keys.MAX_RETRIES] ?: 2,
                enablePhantomTankDetection = prefs[Keys.ENABLE_PHANTOM_TANK_DETECTION] ?: false,
                gifSampleFps = (prefs[Keys.GIF_SAMPLE_FPS] ?: 2f).coerceIn(0.5f, 12f),
                videoSampleFrames = com.example.albumassistant.data.service.VideoMediaHelper.normalizeFrameCount(prefs[Keys.VIDEO_SAMPLE_FRAMES] ?: 4),
                videoSampleStrategy = com.example.albumassistant.data.service.VideoMediaHelper.normalizeStrategy(prefs[Keys.VIDEO_SAMPLE_STRATEGY]),
                lastRunVersionCode = prefs[Keys.LAST_RUN_VERSION_CODE] ?: 0,
                favoriteFolders = prefs[Keys.FAVORITE_FOLDERS] ?: emptySet(),
                favoriteImages = prefs[Keys.FAVORITE_IMAGES] ?: emptySet(),
                gallerySortBy = prefs[Keys.GALLERY_SORT_BY] ?: "name",
                gallerySortOrder = prefs[Keys.GALLERY_SORT_ORDER] ?: "asc"
            )
        }
    }
}
