package com.kestrel.app.provider

import com.kestrel.app.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow

data class ProviderCandidate(
    val name: String,
    val model: String,
    val provider: ModelProvider
)

/**
 * Tries configured providers in order. A fallback notice is emitted in the chat result
 * whenever Kestrel successfully switches away from the primary endpoint.
 */
class FallbackModelProvider(
    private val candidates: List<ProviderCandidate>
) : ModelProvider {
    init {
        require(candidates.isNotEmpty()) { "At least one configured provider is required." }
    }

    override suspend fun complete(req: ChatRequest): ChatResponse {
        var lastError: Throwable? = null
        candidates.forEachIndexed { index, candidate ->
            try {
                val response = candidate.provider.complete(req.copy(model = candidate.model))
                if (index == 0) return response
                val notice = "Kestrel switched to fallback provider '${candidate.name}' after the previous provider failed.\n\n"
                return response.copy(
                    message = response.message.copy(content = notice + response.message.content)
                )
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                lastError = error
            }
        }
        throw lastError ?: ProviderError.InvalidResponse()
    }

    override fun stream(req: ChatRequest): Flow<ChatChunk> = flow {
        var lastError: Throwable? = null
        candidates.forEachIndexed { index, candidate ->
            var responseStarted = false
            try {
                candidate.provider.stream(req.copy(model = candidate.model)).collect { chunk ->
                    if (!responseStarted && index > 0) {
                        emit(ChatChunk(text = "Kestrel switched to fallback provider '${candidate.name}' after the previous provider failed.\n\n"))
                    }
                    if (chunk.text.isNotEmpty() || chunk.toolCalls.isNotEmpty() || chunk.finished) {
                        responseStarted = true
                    }
                    emit(chunk)
                }
                if (index > 0 && !responseStarted) {
                    emit(ChatChunk(text = "Kestrel used fallback provider '${candidate.name}'.\n\n"))
                }
                return@flow
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (responseStarted) throw error
                lastError = error
            }
        }
        throw lastError ?: ProviderError.InvalidResponse()
    }

    override suspend fun listModels(): List<ModelInfo> = candidates.first().provider.listModels()

    override suspend fun ping(): PingResult {
        var last: PingResult? = null
        candidates.forEach { candidate ->
            val result = candidate.provider.ping()
            if (result.ok) return result
            last = result
        }
        return last ?: PingResult(false, "No configured provider could be reached.")
    }
}
