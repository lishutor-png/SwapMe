package com.example.ai

import com.example.domain.model.ExecutionProvider

data class SessionSelectionResult<T>(
    val session: T,
    val providerUsed: ExecutionProvider,
    val usedCpuFallback: Boolean,
    val fallbackReason: String? = null,
)

/**
 * Memilih Execution Provider dengan CPU/XNNPACK sebagai baseline wajib.
 * Bila NNAPI diminta tetapi gagal diinisialisasi, otomatis melakukan fallback ke CPU/XNNPACK.
 */
class ExecutionProviderSelector {

    fun <T> createWithFallback(
        requestedProvider: ExecutionProvider,
        createNnapi: () -> T,
        createCpuXnnpack: () -> T,
    ): SessionSelectionResult<T> {
        if (requestedProvider == ExecutionProvider.NNAPI_WITH_CPU_FALLBACK) {
            return try {
                SessionSelectionResult(
                    session = createNnapi(),
                    providerUsed = ExecutionProvider.NNAPI_WITH_CPU_FALLBACK,
                    usedCpuFallback = false,
                )
            } catch (t: Throwable) {
                val cpuSession = createCpuXnnpack()
                SessionSelectionResult(
                    session = cpuSession,
                    providerUsed = ExecutionProvider.CPU_XNNPACK,
                    usedCpuFallback = true,
                    fallbackReason = t.message ?: t::class.java.simpleName,
                )
            }
        }

        return SessionSelectionResult(
            session = createCpuXnnpack(),
            providerUsed = ExecutionProvider.CPU_XNNPACK,
            usedCpuFallback = false,
        )
    }
}
