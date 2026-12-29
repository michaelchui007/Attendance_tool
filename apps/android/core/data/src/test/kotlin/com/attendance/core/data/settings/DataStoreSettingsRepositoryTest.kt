package com.attendance.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.DateRule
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
import kotlin.test.assertNull

/** 验证配置仓库的保存、重置、拦截和损坏回退。 */
class DataStoreSettingsRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val scopes = mutableListOf<CoroutineScope>()

    private val custom = CalculationSettings(
        standardMinutes = 450,
        workdayStart = "08:30",
        workdayEnd = "17:30",
        lunchStart = null,
        lunchEnd = null,
        dateRules = listOf(
            DateRule("summer", "暑期", "2026-07-01", "2026-07-31", "08:00", "16:30", "11:30", "12:30"),
        ),
    )

    /**
     * 为当前用例创建独立的存储实例。
     *
     * Returns:
     *     底层 DataStore 与其上的配置仓库。
     */
    private fun open(): Pair<DataStore<Preferences>, DataStoreSettingsRepository> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val dataStore = SettingsDataStoreFactory.create(tempDir.resolve(STORE_FILE).toFile(), scope)
        return dataStore to DataStoreSettingsRepository(dataStore)
    }

    @AfterEach
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }

    @Test
    fun `未保存时输出默认配置`() = runBlocking {
        val (_, repository) = open()

        val snapshot = repository.settings.first()

        assertEquals(CalculationSettings(), snapshot.settings)
        assertNull(snapshot.loadError)
    }

    @Test
    fun `保存后读取到新配置`() = runBlocking {
        val (_, repository) = open()

        repository.update(custom)

        assertEquals(custom, repository.settings.first().settings)
    }

    @Test
    fun `重置后恢复默认配置`() = runBlocking {
        val (_, repository) = open()
        repository.update(custom)

        repository.reset()

        assertEquals(CalculationSettings(), repository.settings.first().settings)
    }

    @Test
    fun `无效配置不会写入`() = runBlocking {
        val (_, repository) = open()

        val error = assertFailsWith<IllegalArgumentException> {
            repository.update(CalculationSettings(standardMinutes = 0))
        }

        assertEquals("标准工时须为1～1440的整数分钟", error.message)
        assertEquals(CalculationSettings(), repository.settings.first().settings)
    }

    @Test
    fun `无法解析的已保存内容回退默认并提示`() = runBlocking {
        val (dataStore, repository) = open()
        dataStore.edit { it[DataStoreSettingsRepository.SETTINGS_KEY] = "{" }

        val snapshot = repository.settings.first()

        assertEquals(CalculationSettings(), snapshot.settings)
        assertEquals(DataStoreSettingsRepository.LOAD_ERROR, snapshot.loadError)
    }

    @Test
    fun `未通过校验的已保存内容回退默认并提示`() = runBlocking {
        val (dataStore, repository) = open()
        dataStore.edit {
            it[DataStoreSettingsRepository.SETTINGS_KEY] = SettingsCodec.encode(CalculationSettings(standardMinutes = 0))
        }

        val snapshot = repository.settings.first()

        assertEquals(CalculationSettings(), snapshot.settings)
        assertEquals(DataStoreSettingsRepository.LOAD_ERROR, snapshot.loadError)
    }

    @Test
    fun `存储文件损坏时回退默认配置`() = runBlocking {
        tempDir.resolve(STORE_FILE).toFile().writeBytes(byteArrayOf(0x0F, 0x00))
        val (_, repository) = open()

        val snapshot = repository.settings.first()

        assertEquals(CalculationSettings(), snapshot.settings)
        assertNull(snapshot.loadError)
    }

    private companion object {
        const val STORE_FILE = "settings.preferences_pb"
    }
}
