package com.lolet.omnilect.data.repository

import android.content.Context
import com.lolet.omnilect.data.model.MediaComposition
import com.lolet.omnilect.data.network.OmniLectApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Repository responsible for managing media composition data.
 * Handles both local asset loading and network-based ZIP ingestion.
 */
class CompositionRepository(context: Context) {

    private val appContext = context.applicationContext

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // High-capacity network gateway for long-running AI workloads (Gemma + TTS)
    private val heavyWorkloadClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.MINUTES) // Handshake timeout
        .readTimeout(10, TimeUnit.MINUTES)    // Data packet interval timeout
        .writeTimeout(10, TimeUnit.MINUTES)   // Payload transmission timeout
        .build()

    // Retrofit Initialization targeting Emulator Loopback (10.0.2.2)
    private val retrofit = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:8000/")
        .client(heavyWorkloadClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    private val apiService = retrofit.create(OmniLectApiService::class.java)

    /**
     * Downloads, extracts, and parses a translation package from the backend.
     * 
     * @param videoId The identifier for the video translation to fetch.
     * @return A Result wrapping the [MediaComposition] with absolute local file paths.
     */
    suspend fun downloadAndExtractPack(videoId: String): Result<MediaComposition> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getTranslationPackage(videoId)
            if (!response.isSuccessful || response.body() == null) {
                return@withContext Result.failure(IOException("Failed to download package: ${response.message()}"))
            }

            // 1. Stream ZIP content directly to cacheDir to avoid memory spikes
            val tempZipFile = File(appContext.cacheDir, "temp_translation_$videoId.zip")
            response.body()!!.byteStream().use { input ->
                FileOutputStream(tempZipFile).use { output ->
                    input.copyTo(output)
                }
            }

            // 2. Extract ZIP contents to a dedicated session directory in filesDir
            val sessionDir = File(appContext.filesDir, "session_$videoId")
            if (sessionDir.exists()) sessionDir.deleteRecursively()
            sessionDir.mkdirs()

            ZipInputStream(tempZipFile.inputStream()).use { zipInput ->
                var entry = zipInput.nextEntry
                while (entry != null) {
                    val file = File(sessionDir, entry.name)
                    if (entry.isDirectory) {
                        file.mkdirs()
                    } else {
                        file.parentFile?.mkdirs()
                        FileOutputStream(file).use { output ->
                            zipInput.copyTo(output)
                        }
                    }
                    zipInput.closeEntry()
                    entry = zipInput.nextEntry
                }
            }

            // 3. Cleanup: Delete the temporary ZIP file
            tempZipFile.delete()

            // 4. Parse the extracted manifest.json
            val manifestFile = File(sessionDir, "manifest.json")
            if (!manifestFile.exists()) {
                return@withContext Result.failure(IOException("manifest.json not found in package root"))
            }

            val manifestJson = manifestFile.readText()
            val rawComposition = json.decodeFromString<MediaComposition>(manifestJson)

            // 5. Transform relative paths in the manifest to absolute local file paths
            val resolvedComposition = rawComposition.copy(
                baseBackgroundAudioTrack = File(sessionDir, rawComposition.baseBackgroundAudioTrack).absolutePath,
                compositionPlaylist = rawComposition.compositionPlaylist.map { segment ->
                    segment.copy(
                        vocalAssetLocalPath = File(sessionDir, segment.vocalAssetLocalPath).absolutePath
                    )
                }
            )

            Result.success(resolvedComposition)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Legacy asset-based loader for testing or initial setup.
     */
    suspend fun loadComposition(assetFileName: String): Result<MediaComposition> = withContext(Dispatchers.IO) {
        try {
            val jsonString = appContext.assets.open(assetFileName).bufferedReader().use { it.readText() }
            val composition = json.decodeFromString<MediaComposition>(jsonString)
            Result.success(composition)
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: SerializationException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
