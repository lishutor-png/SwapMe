package com.example

import com.example.ai.ExecutionProviderSelector
import com.example.domain.model.ExecutionProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionProviderSelectorTest {

    private val selector = ExecutionProviderSelector()

    @Test
    fun cpuBaseline_selectsCpuXnnpackWithoutFallback() {
        val result = selector.createWithFallback(
            requestedProvider = ExecutionProvider.CPU_XNNPACK,
            createNnapi = { error("Should not be called") },
            createCpuXnnpack = { "cpu-session" },
        )
        assertEquals("cpu-session", result.session)
        assertEquals(ExecutionProvider.CPU_XNNPACK, result.providerUsed)
        assertFalse(result.usedCpuFallback)
    }

    @Test
    fun nnapiRequested_whenSupported_usesNnapi() {
        val result = selector.createWithFallback(
            requestedProvider = ExecutionProvider.NNAPI_WITH_CPU_FALLBACK,
            createNnapi = { "nnapi-session" },
            createCpuXnnpack = { "cpu-session" },
        )
        assertEquals("nnapi-session", result.session)
        assertEquals(ExecutionProvider.NNAPI_WITH_CPU_FALLBACK, result.providerUsed)
        assertFalse(result.usedCpuFallback)
    }

    @Test
    fun nnapiRequested_whenInitFails_fallsBackToCpuXnnpack() {
        val result = selector.createWithFallback(
            requestedProvider = ExecutionProvider.NNAPI_WITH_CPU_FALLBACK,
            createNnapi = { throw IllegalStateException("NNAPI unsupported operator") },
            createCpuXnnpack = { "cpu-fallback-session" },
        )
        assertEquals("cpu-fallback-session", result.session)
        assertEquals(ExecutionProvider.CPU_XNNPACK, result.providerUsed)
        assertTrue(result.usedCpuFallback)
        assertTrue(result.fallbackReason!!.contains("NNAPI"))
    }
}
