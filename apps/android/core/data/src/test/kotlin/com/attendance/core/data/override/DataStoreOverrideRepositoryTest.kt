package com.attendance.core.data.override

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 验证人工修订按员工隔离、增删替换和坏数据回退。 */
class DataStoreOverrideRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val scopes = mutableListOf<CoroutineScope>()

    private fun open(): Pair<DataStore<Preferences>, DataStoreOverrideRepository> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val dataStore = SettingsDataStoreFactory.create(tempDir.resolve(STORE_FILE).toFile(), scope)
        return dataStore to DataStoreOverrideRepository(dataStore)
    }

    @AfterEach
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }

    @Test
    fun `未保存时输出空修订`() = runBlocking {
        val (_, repository) = open()

        val snapshot = repository.observe("tester").first()

        assertTrue(snapshot.overrides.isEmpty())
        assertNull(snapshot.loadError)
    }

    @Test
    fun `修订按员工隔离并按日期排序`() = runBlocking {
        val (_, repository) = open()
        repository.replace(
            "tester",
            listOf(override("2026-12-09"), override("2026-12-08")),
        )
        repository.replace("other", listOf(override("2026-12-10")))

        assertEquals(
            listOf("2026-12-08", "2026-12-09"),
            repository.observe("tester").first().overrides.map { it.workDate },
        )
        assertEquals(listOf("2026-12-10"), repository.observe("other").first().overrides.map { it.workDate })
    }

    @Test
    fun `新增替换删除和清空生效`() = runBlocking {
        val (_, repository) = open()
        repository.upsert("tester", override("2026-12-08", 120))
        repository.upsert("tester", override("2026-12-08", 480))
        assertEquals(480, repository.observe("tester").first().overrides.single().compensatoryLeaveMinutes)

        repository.remove("tester", "2026-12-08")
        assertTrue(repository.observe("tester").first().overrides.isEmpty())

        repository.replace("tester", listOf(override("2026-12-09")))
        repository.clear("tester")
        assertTrue(repository.observe("tester").first().overrides.isEmpty())
    }

    @Test
    fun `无法解析的已保存内容回退空列表并提示`() = runBlocking {
        val (dataStore, repository) = open()
        dataStore.edit { it[DataStoreOverrideRepository.OVERRIDES_KEY] = "{" }

        val snapshot = repository.observe("tester").first()

        assertTrue(snapshot.overrides.isEmpty())
        assertEquals(DataStoreOverrideRepository.LOAD_ERROR, snapshot.loadError)
    }

    private fun override(workDate: String, minutes: Int? = null) = StoredDayOverride(
        workDate = workDate,
        compensatoryLeaveMinutes = minutes,
    )

    private companion object {
        const val STORE_FILE = "overrides.preferences_pb"
    }
}
