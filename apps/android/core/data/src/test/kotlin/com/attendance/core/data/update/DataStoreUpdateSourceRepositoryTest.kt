package com.attendance.core.data.update

import com.attendance.core.data.settings.SettingsDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DataStoreUpdateSourceRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val scopes = mutableListOf<CoroutineScope>()

    private fun open(): DataStoreUpdateSourceRepository {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return DataStoreUpdateSourceRepository(
            SettingsDataStoreFactory.create(tempDir.resolve("update.preferences_pb").toFile(), scope),
        )
    }

    @AfterEach
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }

    @Test
    fun `默认使用内置来源并可保存自定义地址`() = runBlocking {
        val repository = open()
        assertEquals("", repository.sourceUrl.first())

        repository.update(" https://updates.example.com/manifest.json ")

        assertEquals("https://updates.example.com/manifest.json", repository.sourceUrl.first())
    }

    @Test
    fun `非 HTTPS 地址被拒绝`() = runBlocking {
        val repository = open()

        assertFailsWith<IllegalArgumentException> {
            repository.update("http://updates.example.com/manifest.json")
        }
    }
}
