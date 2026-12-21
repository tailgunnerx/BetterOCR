package com.tailgunnerx.cipherscan.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val Context.settingsDataStore by preferencesDataStore(name = "cipherscan_prefs")

data class UserSettings(
    val isProUnlocked: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val preferredQuality: OcrQualityMode = OcrQualityMode.FAST,
    val selectedLanguage: String = "eng"
)

class ScanRepository(private val context: Context) {

    private val vaultDir = File(context.filesDir, "vault").apply { mkdirs() }
    val imagesDir = File(vaultDir, "images").apply { mkdirs() }
    private val indexFile = File(vaultDir, "documents.json")

    private val _documents = MutableStateFlow<List<ScanDocument>>(emptyList())
    val documents: StateFlow<List<ScanDocument>> = _documents.asStateFlow()

    val settings: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            isProUnlocked = prefs[KEY_PRO_UNLOCKED] ?: false,
            biometricLockEnabled = prefs[KEY_BIOMETRIC_LOCK] ?: false,
            preferredQuality = prefs[KEY_QUALITY_MODE]?.let {
                runCatching { OcrQualityMode.valueOf(it) }.getOrDefault(OcrQualityMode.FAST)
            } ?: OcrQualityMode.FAST,
            selectedLanguage = prefs[KEY_LANGUAGE] ?: "eng"
        )
    }

    suspend fun loadDocuments() = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) {
            _documents.value = emptyList()
            return@withContext
        }
        val parsed = runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    add(parseDocument(arr.getJSONObject(i)))
                }
            }.sortedByDescending { it.updatedAtMillis }
        }.getOrDefault(emptyList())
        _documents.value = parsed
    }

    suspend fun upsertDocument(doc: ScanDocument, enforceFreeLimit: Boolean): Boolean = withContext(Dispatchers.IO) {
        val current = _documents.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == doc.id }
        if (existingIdx >= 0) {
            current[existingIdx] = doc.copy(updatedAtMillis = System.currentTimeMillis())
        } else {
            if (enforceFreeLimit && current.size >= FreeTierLimits.MAX_FREE_ARCHIVE_DOCS) {
                return@withContext false
            }
            current.add(0, doc)
        }
        persist(current)
        _documents.value = current.sortedByDescending { it.updatedAtMillis }
        true
    }

    suspend fun deleteDocument(docId: String) = withContext(Dispatchers.IO) {
        val current = _documents.value.toMutableList()
        val removed = current.firstOrNull { it.id == docId }
        current.removeAll { it.id == docId }
        removed?.pages?.forEach { page ->
            runCatching { File(page.imagePath).delete() }
        }
        persist(current)
        _documents.value = current
    }

    fun searchDocuments(query: String): List<ScanDocument> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return _documents.value
        return _documents.value.filter { doc ->
            doc.title.lowercase().contains(q) ||
                doc.combinedText.lowercase().contains(q) ||
                doc.language.lowercase().contains(q)
        }
    }

    suspend fun setProUnlocked(unlocked: Boolean) {
        context.settingsDataStore.edit { it[KEY_PRO_UNLOCKED] = unlocked }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setPreferredQuality(mode: OcrQualityMode) {
        context.settingsDataStore.edit { it[KEY_QUALITY_MODE] = mode.name }
    }

    suspend fun setSelectedLanguage(lang: String) {
        context.settingsDataStore.edit { it[KEY_LANGUAGE] = lang }
    }

    private fun persist(list: List<ScanDocument>) {
        val arr = JSONArray()
        list.forEach { doc ->
            val pagesArr = JSONArray()
            doc.pages.forEach { p ->
                pagesArr.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("imagePath", p.imagePath)
                        put("extractedText", p.extractedText)
                        put("confidence", p.confidence)
                        put("rotationDegrees", p.rotationDegrees)
                        put("filterMode", p.filterMode.name)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", doc.id)
                    put("title", doc.title)
                    put("createdAtMillis", doc.createdAtMillis)
                    put("updatedAtMillis", doc.updatedAtMillis)
                    put("language", doc.language)
                    put("qualityMode", doc.qualityMode.name)
                    put("editedText", doc.editedText)
                    put("pages", pagesArr)
                }
            )
        }
        val tmp = File(vaultDir, "documents.json.tmp")
        tmp.writeText(arr.toString(2))
        tmp.renameTo(indexFile)
    }

    private fun parseDocument(obj: JSONObject): ScanDocument {
        val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
        val pages = buildList {
            for (i in 0 until pagesArr.length()) {
                val p = pagesArr.getJSONObject(i)
                add(
                    ScanPage(
                        id = p.optString("id"),
                        imagePath = p.optString("imagePath"),
                        extractedText = p.optString("extractedText"),
                        confidence = p.optInt("confidence", 0),
                        rotationDegrees = p.optInt("rotationDegrees", 0),
                        filterMode = runCatching {
                            ImageFilterMode.valueOf(p.optString("filterMode", ImageFilterMode.ORIGINAL.name))
                        }.getOrDefault(ImageFilterMode.ORIGINAL)
                    )
                )
            }
        }
        return ScanDocument(
            id = obj.optString("id"),
            title = obj.optString("title", "Untitled Scan"),
            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
            updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis()),
            language = obj.optString("language", "eng"),
            qualityMode = runCatching {
                OcrQualityMode.valueOf(obj.optString("qualityMode", OcrQualityMode.FAST.name))
            }.getOrDefault(OcrQualityMode.FAST),
            pages = pages,
            editedText = obj.optString("editedText", "")
        )
    }

    companion object {
        private val KEY_PRO_UNLOCKED = booleanPreferencesKey("pro_unlocked")
        private val KEY_BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        private val KEY_QUALITY_MODE = stringPreferencesKey("quality_mode")
        private val KEY_LANGUAGE = stringPreferencesKey("selected_language")
    }
}
