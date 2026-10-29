package com.mrstream

import com.mrstream.net.ApiClient
import com.mrstream.net.BrowseSection
import com.mrstream.net.InstalledExtension
import com.mrstream.net.ItemDetails
import com.mrstream.net.LibraryItem
import com.mrstream.net.PluginInfo
import com.mrstream.net.RepoInfo
import com.mrstream.net.SearchGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryPage { Browse, AllOwn, Details, Extensions }

data class DetailsUi(
    val item: LibraryItem,
    val loading: Boolean = true,
    val details: ItemDetails? = null,
    val error: String? = null,
)

data class ExtensionsUi(
    val loading: Boolean = false,
    val installed: List<InstalledExtension> = emptyList(),
    val repos: List<RepoInfo> = emptyList(),
    val errors: List<String> = emptyList(),
    /** Plugin internal names or repository URLs with an action in progress. */
    val busy: Set<String> = emptySet(),
)

data class LibraryState(
    val page: LibraryPage = LibraryPage.Browse,
    val loading: Boolean = false,
    /** Movies from Jellyfin and R2. */
    val ownItems: List<LibraryItem> = emptyList(),
    /** Home rows from the installed extensions. */
    val sections: List<BrowseSection> = emptyList(),
    val errors: List<String> = emptyList(),
    val query: String = "",
    val searching: Boolean = false,
    /** Extension search results; null until a search ran for the current query. */
    val searchResults: List<SearchGroup>? = null,
    val details: DetailsUi? = null,
    val extensions: ExtensionsUi = ExtensionsUi(),
    /** One-off message for a snackbar. */
    val message: String? = null,
)

/** The host's movie picker: own files, extension home rows, search, details and extension management. */
class LibraryController(private val scope: CoroutineScope, private val api: () -> ApiClient) {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state

    private var searchJob: Job? = null

    fun ensureLoaded() {
        val s = _state.value
        if (!s.loading && s.ownItems.isEmpty() && s.sections.isEmpty()) load()
    }

    fun load() {
        _state.update { it.copy(loading = true, errors = emptyList()) }
        scope.launch {
            val client = api()
            val own = async { runCatching { client.library() } }
            val browse = async { runCatching { client.browse() } }
            val ownResult = own.await()
            val browseResult = browse.await()
            val errors = buildList {
                ownResult.exceptionOrNull()?.let { add(it.message ?: "Gagal memuat koleksi") }
                ownResult.getOrNull()?.errors?.forEach { add("${it.source}: ${it.message}") }
                browseResult.exceptionOrNull()?.let { add(it.message ?: "Gagal memuat extension") }
                browseResult.getOrNull()?.errors?.forEach { add("${it.source}: ${it.message}") }
            }.distinct()
            _state.update {
                it.copy(
                    loading = false,
                    ownItems = ownResult.getOrNull()?.items ?: it.ownItems,
                    sections = browseResult.getOrNull()?.sections ?: it.sections,
                    errors = errors,
                )
            }
        }
    }

    // ---- Search ----

    fun setQuery(query: String) {
        _state.update { it.copy(query = query, searchResults = if (query.isBlank()) null else it.searchResults) }
        if (query.isBlank()) searchJob?.cancel()
    }

    /** Own files are filtered as you type; extensions are asked when the search key is pressed. */
    fun search() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        _state.update { it.copy(searching = true) }
        searchJob = scope.launch {
            val result = runCatching { api().search(query) }
            _state.update {
                if (it.query.trim() != query) return@update it.copy(searching = false)
                it.copy(
                    searching = false,
                    searchResults = result.getOrNull()?.results ?: emptyList(),
                    message = result.exceptionOrNull()?.message
                        ?: result.getOrNull()?.errors?.takeIf { e -> e.isNotEmpty() }
                            ?.joinToString("\n") { e -> "${e.source}: ${e.message}" },
                )
            }
        }
    }

    // ---- Pages ----

    fun openAllOwn() = _state.update { it.copy(page = LibraryPage.AllOwn) }

    fun openDetails(item: LibraryItem) {
        _state.update { it.copy(page = LibraryPage.Details, details = DetailsUi(item)) }
        scope.launch {
            val result = runCatching { api().details(item.id) }
            _state.update {
                val current = it.details ?: return@update it
                if (current.item.id != item.id) return@update it
                it.copy(
                    details = current.copy(
                        loading = false,
                        details = result.getOrNull(),
                        error = result.exceptionOrNull()?.message,
                    ),
                )
            }
        }
    }

    /** Goes one page back; false when already on the main page (the caller then closes the picker). */
    fun back(): Boolean {
        if (_state.value.page == LibraryPage.Browse) return false
        _state.update { it.copy(page = LibraryPage.Browse) }
        return true
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    // ---- Extension management ----

    fun openExtensions() {
        _state.update { it.copy(page = LibraryPage.Extensions) }
        loadExtensions()
    }

    fun loadExtensions() {
        _state.update { it.copy(extensions = it.extensions.copy(loading = true)) }
        scope.launch {
            val client = api()
            val installed = async { runCatching { client.extensions() } }
            val available = async { runCatching { client.availableExtensions() } }
            val installedResult = installed.await()
            val availableResult = available.await()
            _state.update {
                it.copy(
                    extensions = it.extensions.copy(
                        loading = false,
                        installed = installedResult.getOrNull()?.installed ?: it.extensions.installed,
                        repos = availableResult.getOrNull()?.repos ?: it.extensions.repos,
                        errors = buildList {
                            installedResult.exceptionOrNull()?.message?.let { m -> add(m) }
                            availableResult.exceptionOrNull()?.message?.let { m -> add(m) }
                            availableResult.getOrNull()?.errors?.forEach { e -> add("${e.repo}: ${e.message}") }
                        },
                    ),
                )
            }
        }
    }

    private fun runAction(key: String, success: String, action: suspend (ApiClient) -> Unit) {
        _state.update { it.copy(extensions = it.extensions.copy(busy = it.extensions.busy + key)) }
        scope.launch {
            val result = runCatching { action(api()) }
            _state.update {
                it.copy(
                    extensions = it.extensions.copy(busy = it.extensions.busy - key),
                    message = result.exceptionOrNull()?.message ?: success,
                )
            }
            if (result.isSuccess) {
                loadExtensions()
                // Installed extensions changed: refresh the home rows.
                load()
            }
        }
    }

    fun install(plugin: PluginInfo) {
        val verb = if (plugin.installedVersion != null) "diperbarui" else "dipasang"
        runAction(plugin.internalName, "${plugin.name} $verb") { it.install(plugin) }
    }

    fun uninstall(internalName: String, name: String) =
        runAction(internalName, "$name dihapus") { it.uninstall(internalName) }

    fun addRepo(url: String) = runAction(url, "Repository ditambahkan") { it.addRepo(url.trim()) }

    fun removeRepo(url: String) = runAction(url, "Repository dihapus") { it.removeRepo(url) }
}
