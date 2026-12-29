package com.attendance.core.data.override

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.attendance.core.data.settings.SettingsDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DataStoreSourceChoiceRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val scopes = mutableListOf<CoroutineScope>()

    private fun open(): Pair<DataStore<Preferences>, DataStoreSourceChoiceRepository> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val dataStore = SettingsDataStoreFactory.create(tempDir.resolve("choices.preferences_pb").toFile(), scope)
        return dataStore to DataStoreSourceChoiceRepository(dataStore)
    }

    @AfterEach
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }

    @Test
    fun `选择按员工和日期保存`() = runBlocking {
        val (_, repository) = open()
        val choices = mapOf("tester" to mapOf("2026-12-15" to "0123456789abcdef"))

        repository.replace(choices)

        assertEquals(choices, repository.load())
    }

    @Test
    fun `损坏内容回退空映射`() = runBlocking {
        val (dataStore, repository) = open()
        dataStore.edit { it[DataStoreSourceChoiceRepository.CHOICES_KEY] = "{" }

        assertTrue(repository.load().isEmpty())
    }
}
