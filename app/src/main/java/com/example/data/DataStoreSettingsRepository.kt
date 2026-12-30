package com.example.data

import com.example.domain.model.InferenceSettings
import com.example.domain.repository.SettingsRepository
import com.example.storage.LocalSettingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class DataStoreSettingsRepository(
    private val dataStore: LocalSettingsDataStore,
) : SettingsRepository {

    override val settings: Flow<InferenceSettings> = dataStore.settingsFlow

    override suspend fun updateSettings(transform: (InferenceSettings) -> InferenceSettings) {
        val current = dataStore.settingsFlow.first()
        dataStore.save(transform(current))
    }

    override suspend fun resetConsent() {
        dataStore.resetConsent()
    }
}
