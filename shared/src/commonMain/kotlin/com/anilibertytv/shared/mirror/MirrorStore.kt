package com.anilibertytv.shared.mirror

/** Где запоминается последнее рабочее зеркало (на Android — DataStore). */
interface MirrorStore {
    suspend fun lastWorking(): String?
    suspend fun saveLastWorking(baseUrl: String)
}

/** Хранилище в памяти: для тестов и платформ без постоянного хранения. */
class InMemoryMirrorStore(private var value: String? = null) : MirrorStore {
    override suspend fun lastWorking(): String? = value
    override suspend fun saveLastWorking(baseUrl: String) { value = baseUrl }
}
