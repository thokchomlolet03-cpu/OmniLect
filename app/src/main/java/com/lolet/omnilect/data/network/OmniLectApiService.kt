package com.lolet.omnilect.data.network

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Streaming

/**
 * Retrofit interface for the OmniLect translation backend.
 */
interface OmniLectApiService {
    
    /**
     * Downloads the translation package (ZIP) for the given [videoId].
     * Uses @Streaming to handle binary data efficiently without memory spikes.
     */
    @Streaming
    @GET("translate/{videoId}")
    suspend fun getTranslationPackage(@Path("videoId") videoId: String): Response<ResponseBody>
}
