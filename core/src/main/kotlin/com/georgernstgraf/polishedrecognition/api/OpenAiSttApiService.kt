package com.georgernstgraf.polishedrecognition.api

import com.georgernstgraf.polishedrecognition.api.dto.ModelsResponse
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query

interface OpenAiSttApiService {

    @GET("models")
    suspend fun listModels(
        @Header("Authorization") authorization: String,
        /**
         * #215: optional modality filter for providers that support it
         * (OpenRouter: `?output_modalities=transcription`); `null` sends no
         * query parameter at all, keeping the request byte-identical.
         */
        @Query("output_modalities") outputModalities: String? = null
    ): Response<ModelsResponse>

    @GET("models")
    fun listModelsSync(
        @Header("Authorization") authorization: String,
        /** #215: see [listModels]. */
        @Query("output_modalities") outputModalities: String? = null
    ): Call<ModelsResponse>

    @Multipart
    @POST("audio/transcriptions")
    suspend fun transcribeAudio(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part,
        @Part("model") model: RequestBody,
        @Part("response_format") responseFormat: RequestBody,
        /** Whisper conditioning prompt (#117); null parts are omitted. */
        @Part("prompt") prompt: RequestBody?,
    ): Response<SttResponse>

    @Multipart
    @POST("audio/transcriptions")
    fun transcribeAudioSync(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part,
        @Part("model") model: RequestBody,
        @Part("response_format") responseFormat: RequestBody,
        /** Whisper conditioning prompt (#117); null parts are omitted. */
        @Part("prompt") prompt: RequestBody?,
    ): Call<SttResponse>
}
