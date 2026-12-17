package com.anilibertytv.shared.mirror

/** Где запоминается последнее рабочее зеркало (на Android — DataStore). */
interface MirrorStore {
    suspend fun lastWorking(): String?
    suspend fun saveLastWorking(baseUrl: String)

    /** Зеркало, выбранное вручную в настройках; null — «Авто». */
    suspend fun pinned(): String? = null
    suspend fun savePinned(baseUrl: String?) {}
}

/** Хранилище в памяти: для тестов и платформ без постоянного хранения. */
class InMemoryMirrorStore(private var value: String? = null, private var pin: String? = null) : MirrorStore {
    override suspend fun lastWorking(): String? = value
    override suspend fun saveLastWorking(baseUrl: String) { value = baseUrl }
    override suspend fun pinned(): String? = pin
    override suspend fun savePinned(baseUrl: String?) { pin = baseUrl }
}
