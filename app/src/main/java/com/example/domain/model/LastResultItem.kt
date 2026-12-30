package com.example.domain.model

data class LastResultItem(
    val id: String,
    val beforeImagePath: String,
    val afterImagePath: String,
    val rawSwapPath: String? = null,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputFormat: OutputFormat,
    val executionProvider: ExecutionProvider,
    val usedCpuFallback: Boolean,
    val createdAtEpochMs: Long,
)
