package com.inventionstudio.storage

import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.CustomFormBlueprint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Swappable persistence contract for character blueprints (`.character`),
 * custom jointed form assets (`.asset`), and figure studies (`.hampton`).
 */
interface StudioStorageRepository {
    suspend fun listCharacters(): List<CharacterBlueprint>
    suspend fun saveCharacter(blueprint: CharacterBlueprint)
    suspend fun deleteCharacter(id: String)

    suspend fun listCustomForms(): List<CustomFormBlueprint> = emptyList()
    suspend fun saveCustomForm(blueprint: CustomFormBlueprint) {}
    suspend fun deleteCustomForm(id: String) {}

    suspend fun listProjects(): List<ProjectSummary>
    suspend fun loadProject(id: String): HamptonProject?
    suspend fun saveProject(project: HamptonProject)
    suspend fun deleteProject(id: String)
}

/**
 * Minimal cross-platform file store abstraction backed by `java.io.File` on JVM/Android.
 */
interface PlatformFileStore {
    suspend fun ensureDirectory(relativeDir: String)
    suspend fun listFileNames(relativeDir: String, suffix: String): List<String>
    suspend fun readText(relativeDir: String, fileName: String): String?
    suspend fun writeText(relativeDir: String, fileName: String, content: String)
    suspend fun deleteFile(relativeDir: String, fileName: String): Boolean
    suspend fun exists(relativeDir: String, fileName: String): Boolean
}

expect fun createPlatformFileStore(rootDirPath: String): PlatformFileStore

/**
 * Lightweight JSON file repository storing `<root>/characters/<id>.character.json`
 * and `<root>/projects/<id>.hampton.json`, seeding [CharacterPresets.all] on first launch.
 */
class FileStudioStorageRepository(
    private val rootDirPath: String,
    private val fileStore: PlatformFileStore = createPlatformFileStore(rootDirPath),
) : StudioStorageRepository {

    private val initMutex = Mutex()
    private var initialized = false

    private val json: Json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    override suspend fun listCharacters(): List<CharacterBlueprint> {
        ensureInitialized()
        val files = fileStore.listFileNames(CHARACTERS_DIR, CHARACTER_SUFFIX)
        val characters = ArrayList<CharacterBlueprint>(files.size)
        for (fileName in files) {
            val raw = fileStore.readText(CHARACTERS_DIR, fileName) ?: continue
            runCatching { json.decodeFromString<CharacterBlueprint>(raw) }
                .getOrNull()
                ?.let { characters.add(it) }
        }
        return characters.sortedWith(
            compareBy<CharacterBlueprint> { presetSortRank(it.id) }
                .thenBy { it.name.lowercase() },
        )
    }

    override suspend fun saveCharacter(blueprint: CharacterBlueprint) {
        ensureInitialized()
        val fileName = characterFileName(blueprint.id)
        val encoded = json.encodeToString(blueprint)
        fileStore.writeText(CHARACTERS_DIR, fileName, encoded)
    }

    override suspend fun deleteCharacter(id: String) {
        ensureInitialized()
        fileStore.deleteFile(CHARACTERS_DIR, characterFileName(id))
    }

    override suspend fun listCustomForms(): List<CustomFormBlueprint> {
        ensureInitialized()
        val files = fileStore.listFileNames(ASSETS_DIR, ASSET_SUFFIX)
        val out = ArrayList<CustomFormBlueprint>(files.size)
        for (fileName in files) {
            val raw = fileStore.readText(ASSETS_DIR, fileName) ?: continue
            runCatching { json.decodeFromString<CustomFormBlueprint>(raw) }
                .getOrNull()
                ?.let { out.add(it) }
        }
        return out.sortedBy { it.name.lowercase() }
    }

    override suspend fun saveCustomForm(blueprint: CustomFormBlueprint) {
        ensureInitialized()
        val encoded = json.encodeToString(blueprint)
        fileStore.writeText(ASSETS_DIR, assetFileName(blueprint.id), encoded)
    }

    override suspend fun deleteCustomForm(id: String) {
        ensureInitialized()
        fileStore.deleteFile(ASSETS_DIR, assetFileName(id))
    }

    override suspend fun listProjects(): List<ProjectSummary> {
        ensureInitialized()
        val files = fileStore.listFileNames(PROJECTS_DIR, PROJECT_SUFFIX)
        val summaries = ArrayList<ProjectSummary>(files.size)
        for (fileName in files) {
            val raw = fileStore.readText(PROJECTS_DIR, fileName) ?: continue
            runCatching { json.decodeFromString<HamptonProject>(raw) }
                .getOrNull()
                ?.let { summaries.add(it.toSummary()) }
        }
        return summaries.sortedWith(
            compareByDescending<ProjectSummary> { it.updatedAtMs }
                .thenBy { it.title.lowercase() },
        )
    }

    override suspend fun loadProject(id: String): HamptonProject? {
        ensureInitialized()
        val raw = fileStore.readText(PROJECTS_DIR, projectFileName(id)) ?: return null
        return runCatching { json.decodeFromString<HamptonProject>(raw) }.getOrNull()
    }

    override suspend fun saveProject(project: HamptonProject) {
        ensureInitialized()
        val fileName = projectFileName(project.id)
        val encoded = json.encodeToString(project)
        fileStore.writeText(PROJECTS_DIR, fileName, encoded)
    }

    override suspend fun deleteProject(id: String) {
        ensureInitialized()
        fileStore.deleteFile(PROJECTS_DIR, projectFileName(id))
    }

    private suspend fun ensureInitialized() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            fileStore.ensureDirectory(CHARACTERS_DIR)
            fileStore.ensureDirectory(ASSETS_DIR)
            fileStore.ensureDirectory(PROJECTS_DIR)

            val hasSeedMarker = fileStore.exists(CHARACTERS_DIR, SEED_MARKER_FILE)
            val existingChars = fileStore.listFileNames(CHARACTERS_DIR, CHARACTER_SUFFIX)
            if (!hasSeedMarker && existingChars.isEmpty()) {
                for (preset in CharacterPresets.all) {
                    val encoded = json.encodeToString(preset)
                    fileStore.writeText(CHARACTERS_DIR, characterFileName(preset.id), encoded)
                }
                fileStore.writeText(CHARACTERS_DIR, SEED_MARKER_FILE, "seeded=1\n")
            }
            initialized = true
        }
    }

    private fun characterFileName(id: String): String = "${sanitizeId(id)}$CHARACTER_SUFFIX"

    private fun assetFileName(id: String): String = "${sanitizeId(id)}$ASSET_SUFFIX"

    private fun projectFileName(id: String): String = "${sanitizeId(id)}$PROJECT_SUFFIX"

    private fun sanitizeId(rawId: String): String {
        val cleaned = buildString(rawId.length) {
            for (ch in rawId.trim()) {
                if (ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.') {
                    append(ch)
                } else {
                    append('_')
                }
            }
        }
        require(cleaned.isNotEmpty() && cleaned != "." && cleaned != "..") {
            "Invalid storage identifier: '$rawId'"
        }
        return cleaned
    }

    private fun presetSortRank(id: String): Int {
        val idx = CharacterPresets.all.indexOfFirst { it.id == id }
        return if (idx >= 0) idx else Int.MAX_VALUE
    }

    companion object {
        private const val CHARACTERS_DIR = "characters"
        private const val ASSETS_DIR = "assets"
        private const val PROJECTS_DIR = "projects"
        private const val CHARACTER_SUFFIX = ".character.json"
        private const val ASSET_SUFFIX = ".asset.json"
        private const val PROJECT_SUFFIX = ".hampton.json"
        private const val SEED_MARKER_FILE = ".presets_seeded"
    }
}
