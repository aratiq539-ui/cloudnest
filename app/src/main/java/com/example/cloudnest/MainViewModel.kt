package com.example.cloudnest

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cloudnest.data.ActivityItem
import com.example.cloudnest.data.AppStorage
import com.example.cloudnest.data.Category
import com.example.cloudnest.data.CategoryStat
import com.example.cloudnest.data.ChatInfo
import com.example.cloudnest.data.DeviceCleaner
import com.example.cloudnest.data.CloudDb
import com.example.cloudnest.data.CloudFile
import com.example.cloudnest.data.EmptyFileException
import com.example.cloudnest.data.FileScanner
import com.example.cloudnest.data.Folder
import com.example.cloudnest.data.UploadSource
import com.example.cloudnest.data.hasAllFilesAccess
import com.example.cloudnest.net.TelegramException
import com.example.cloudnest.net.UserAuth
import com.example.cloudnest.work.BackupScheduler
import com.example.cloudnest.work.BackupService
import com.example.cloudnest.work.Block
import com.example.cloudnest.work.SyncBus
import com.example.cloudnest.work.SyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class Listing(
    val folderId: String = CloudDb.ROOT,
    val crumbs: List<Folder> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val files: List<CloudFile> = emptyList(),
    val query: String = "",
)

data class Transfer(
    val name: String,
    val done: Long,
    val total: Long,
    val index: Int,
    val count: Int,
    val upload: Boolean,
)

data class SetupState(
    val loading: Boolean = false,
    val error: String? = null,
    val chats: List<ChatInfo> = emptyList(),
)

data class Prefs(
    val onboardingDone: Boolean,
    val permissionsDone: Boolean,
    val backupAll: Boolean,
    val autoSaveNew: Boolean,
    val autoDelete: Boolean,
    val deleteDelayHours: Int,
    val wifiOnly: Boolean,
    val excludedFolders: Set<String>,
    val categories: Set<Category>,
    val lastBackupAt: Long,
    val lastError: String,
    val chatTitle: String,
    val indexSavedAt: Long,
    val chargingOnly: Boolean,
    val pausedUntil: Long,
    val appLock: Boolean,
    val pendingCount: Int,
    val bundleSmall: Boolean,
    val mode: String,
    val themeMode: String,
    val accent: String,
)

data class LibraryStats(
    val total: Int = 0,
    val totalSize: Long = 0,
    val byCategory: List<CategoryStat> = emptyList(),
    val recent: List<CloudFile> = emptyList(),
    val backedUpCount: Int = 0,
    val deletedCount: Int = 0,
    val freedBytes: Long = 0,
)

data class TgCheck(
    val running: Boolean = false,
    val ok: Boolean? = null,
    val detail: String = "",
)

data class PreviewState(
    val file: CloudFile,
    val local: File? = null,
    val loading: Boolean = true,
    val done: Long = 0,
    val error: String? = null,
)

@OptIn(FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CloudNestApp
    private val db = app.db
    private val repo = app.repo
    private val api = app.api
    private val botApi = app.botApi
    private val settings = app.settings

    private val _configured = MutableStateFlow(settings.isConfigured)
    val configured: StateFlow<Boolean> = _configured.asStateFlow()

    private val _setup = MutableStateFlow(SetupState())
    val setup: StateFlow<SetupState> = _setup.asStateFlow()

    private val _listing = MutableStateFlow(Listing())
    val listing: StateFlow<Listing> = _listing.asStateFlow()

    private val _transfer = MutableStateFlow<Transfer?>(null)
    val transfer: StateFlow<Transfer?> = _transfer.asStateFlow()

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    private val _prefs = MutableStateFlow(readPrefs())
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    val sync: StateFlow<SyncState> = SyncBus.state

    val userAuth: StateFlow<UserAuth> = app.userApi.auth
    val userAvailable: Boolean get() = app.userApi.isAvailable

    private val _activity = MutableStateFlow<List<ActivityItem>>(emptyList())
    val activity: StateFlow<List<ActivityItem>> = _activity.asStateFlow()

    private val _storage = MutableStateFlow(0L to 0L)
    val storage: StateFlow<Pair<Long, Long>> = _storage.asStateFlow()

    private val _freeable = MutableStateFlow(0 to 0L)
    val freeable: StateFlow<Pair<Int, Long>> = _freeable.asStateFlow()

    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private var backgroundedAt = 0L
    private var firstLaunch = true

    private val _stats = MutableStateFlow(LibraryStats())
    val stats: StateFlow<LibraryStats> = _stats.asStateFlow()

    private val _libraryCategory = MutableStateFlow<Category?>(null)
    val libraryCategory: StateFlow<Category?> = _libraryCategory.asStateFlow()

    private val _library = MutableStateFlow<List<CloudFile>>(emptyList())
    val library: StateFlow<List<CloudFile>> = _library.asStateFlow()

    private val _libraryStarred = MutableStateFlow(false)
    val libraryStarred: StateFlow<Boolean> = _libraryStarred.asStateFlow()

    private val _folders = MutableStateFlow<List<String>>(emptyList())
    val folders: StateFlow<List<String>> = _folders.asStateFlow()

    private val _tg = MutableStateFlow(TgCheck())
    val tg: StateFlow<TgCheck> = _tg.asStateFlow()

    private val _pending = MutableStateFlow<Int?>(null)
    val pending: StateFlow<Int?> = _pending.asStateFlow()

    private val _preview = MutableStateFlow<PreviewState?>(null)
    val preview: StateFlow<PreviewState?> = _preview.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var previewJob: Job? = null

    init {
        if (settings.isConfigured) refresh()
        viewModelScope.launch {
            app.userApi.auth.collect { auth ->
                if (auth is UserAuth.Ready && settings.isUserMode) {
                    settings.chatTitle = str(R.string.saved_messages)
                    reloadPrefs()
                    _configured.value = true
                    refresh()
                }
            }
        }
        viewModelScope.launch {
            var wasRunning = false
            SyncBus.state.sample(500).collect { state ->
                if (state.running) {
                    if (state.index % 5 == 0) withContext(Dispatchers.IO) { loadStats() }
                } else if (wasRunning) {
                    withContext(Dispatchers.IO) {
                        reload()
                        loadFreeable()
                    }
                }
                wasRunning = state.running
                _prefs.value = readPrefs()
            }
        }
    }

    // ---------- helpers ----------

    private fun str(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private fun say(@StringRes id: Int, vararg args: Any) {
        _messages.tryEmit(str(id, *args))
    }

    private fun friendly(e: Throwable): String = when {
        e is TelegramException && settings.isUserMode -> e.message ?: "Telegram error"
        e is TelegramException && e.code == 401 -> str(R.string.err_token)
        e is TelegramException && (e.code == 400 || e.code == 403) -> str(R.string.err_chat, e.message.orEmpty())
        e is TelegramException -> e.message ?: "Telegram error"
        e is UnknownHostException || e is SocketTimeoutException -> str(R.string.err_network)
        e is EmptyFileException -> str(R.string.err_empty)
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun readPrefs() = Prefs(
        onboardingDone = settings.onboardingDone,
        permissionsDone = settings.permissionsStepDone,
        backupAll = settings.backupAll,
        autoSaveNew = settings.autoSaveNew,
        autoDelete = settings.autoDelete,
        deleteDelayHours = settings.deleteDelayHours,
        wifiOnly = settings.wifiOnly,
        excludedFolders = settings.excludedFolders,
        categories = settings.enabledCategories(),
        lastBackupAt = settings.lastBackupAt,
        lastError = settings.lastError,
        chatTitle = settings.chatTitle,
        indexSavedAt = settings.indexSavedAt,
        chargingOnly = settings.chargingOnly,
        pausedUntil = settings.pausedUntil,
        appLock = settings.appLock,
        pendingCount = settings.pendingCount,
        bundleSmall = settings.bundleSmall,
        mode = settings.mode,
        themeMode = settings.themeMode,
        accent = settings.accent,
    )

    fun reloadPrefs() {
        _prefs.value = readPrefs()
    }

    private fun runJob(block: suspend () -> Unit) {
        if (_working.value) {
            say(R.string.msg_busy)
            return
        }
        _working.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                _working.value = false
                _transfer.value = null
            }
        }
    }

    // ---------- onboarding and setup ----------

    fun finishOnboarding() {
        settings.onboardingDone = true
        reloadPrefs()
    }

    fun finishPermissions() {
        settings.permissionsStepDone = true
        reloadPrefs()
    }

    fun detectChats(token: String) {
        viewModelScope.launch {
            _setup.value = SetupState(loading = true)
            try {
                val chats = botApi.detectChats(token.trim())
                _setup.value = SetupState(
                    chats = chats,
                    error = if (chats.isEmpty()) str(R.string.detect_none) else null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _setup.value = SetupState(error = friendly(e))
            }
        }
    }

    fun connect(token: String, chatId: String) {
        val t = token.trim()
        val c = chatId.trim()
        viewModelScope.launch {
            _setup.value = SetupState(loading = true)
            try {
                botApi.getMe(t)
                val title = botApi.chatTitle(t, c)
                botApi.testPost(t, c, str(R.string.connected_post))
                settings.mode = "bot"
                settings.botToken = t
                settings.chatId = c
                settings.chatTitle = title
                reloadPrefs()
                _setup.value = SetupState()
                _configured.value = true
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _setup.value = SetupState(error = friendly(e))
            }
        }
    }

    val userProblem: String get() = app.userApi.problem

    val versionName: String = try {
        application.packageManager.getPackageInfo(application.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    fun chooseAccountMode(user: Boolean) {
        settings.mode = if (user) "user" else "bot"
        _setup.value = SetupState()
        reloadPrefs()
    }

    fun startUserLogin(apiId: String, apiHash: String) {
        val id = apiId.trim().toIntOrNull()
        if (id == null || apiHash.isBlank()) {
            _setup.value = SetupState(error = str(R.string.err_api_credentials))
            return
        }
        settings.mode = "user"
        _setup.value = SetupState()
        app.userApi.begin(id, apiHash.trim())
    }

    private fun userStep(block: suspend () -> Unit) {
        viewModelScope.launch {
            _setup.value = SetupState(loading = true)
            try {
                block()
                _setup.value = SetupState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _setup.value = SetupState(error = friendly(e))
            }
        }
    }

    fun submitPhone(phone: String) = userStep { app.userApi.submitPhone(phone) }

    fun submitCode(code: String) = userStep { app.userApi.submitCode(code) }

    fun submitPassword(password: String) = userStep { app.userApi.submitPassword(password) }

    fun disconnect() {
        BackupScheduler.cancelAll(getApplication())
        if (settings.isUserMode) viewModelScope.launch { app.userApi.logout() }
        settings.disconnect()
        BackupService.sync(getApplication(), settings)
        reloadPrefs()
        _listing.value = Listing()
        _stats.value = LibraryStats()
        _configured.value = false
    }

    // ---------- cloud drive ----------

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) { reload() }
    }

    private fun reload() {
        val state = _listing.value
        val next = if (state.query.isNotBlank()) {
            state.copy(crumbs = emptyList(), folders = emptyList(), files = db.search(state.query.trim()))
        } else {
            state.copy(
                crumbs = db.ancestors(state.folderId),
                folders = db.folders(state.folderId),
                files = db.files(state.folderId),
            )
        }
        _listing.update { current ->
            if (current.folderId == state.folderId && current.query == state.query) next else current
        }
        loadStats()
        loadLibrary()
    }

    private fun loadStats() {
        _activity.value = db.activity(8)
        val byCategory = db.stats()
        _stats.value = LibraryStats(
            total = byCategory.sumOf { it.count },
            totalSize = byCategory.sumOf { it.size },
            byCategory = byCategory,
            recent = db.recent(12),
            backedUpCount = db.backedUpCount(),
            deletedCount = db.deletedCount(),
            freedBytes = db.freedBytes(),
        )
    }

    private fun loadFreeable() {
        _freeable.value = if (hasAllFilesAccess()) {
            DeviceCleaner.freeable(db, settings, System.currentTimeMillis())
        } else {
            0 to 0L
        }
    }

    private fun loadLibrary() {
        _library.value = if (_libraryStarred.value) db.starred(3000) else db.byCategory(_libraryCategory.value, 3000)
    }

    fun selectCategory(category: Category?) {
        _libraryStarred.value = false
        _libraryCategory.value = category
        viewModelScope.launch(Dispatchers.IO) { loadLibrary() }
    }

    fun selectStarred() {
        _libraryCategory.value = null
        _libraryStarred.value = true
        viewModelScope.launch(Dispatchers.IO) { loadLibrary() }
    }

    fun refreshLibrary() {
        viewModelScope.launch(Dispatchers.IO) { loadLibrary() }
    }

    fun toggleStar(file: CloudFile) {
        val now = !file.starred
        viewModelScope.launch(Dispatchers.IO) {
            db.setStarred(file.id, now)
            _preview.update { p -> if (p != null && p.file.id == file.id) p.copy(file = p.file.copy(starred = now)) else p }
            reload()
        }
    }

    fun openFolder(id: String) {
        _listing.value = Listing(folderId = id)
        refresh()
    }

    fun search(query: String) {
        _listing.update { it.copy(query = query) }
        refresh()
    }

    fun goUp() {
        val s = _listing.value
        when {
            s.query.isNotEmpty() -> search("")
            s.folderId != CloudDb.ROOT -> openFolder(s.crumbs.dropLast(1).lastOrNull()?.id ?: CloudDb.ROOT)
        }
    }

    fun createFolder(name: String) {
        val parent = _listing.value.folderId
        viewModelScope.launch(Dispatchers.IO) {
            db.insertFolder(parent, name)
            reload()
        }
    }

    fun renameFolder(folder: Folder, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.renameFolder(folder.id, name)
            reload()
        }
    }

    fun renameFile(file: CloudFile, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.renameFile(file.id, name)
            reload()
        }
    }

    fun upload(uris: List<Uri>) {
        uploadInto(uris, _listing.value.folderId)
    }

    /** Files shared to CloudNest from other apps land in a "Shared" folder. */
    fun uploadShared(uris: List<Uri>) {
        if (!settings.isConfigured || uris.isEmpty()) return
        viewModelScope.launch {
            val folderId = withContext(Dispatchers.IO) { db.findOrCreateFolder(CloudDb.ROOT, "Shared") }
            uploadInto(uris, folderId)
        }
    }

    private fun uploadInto(uris: List<Uri>, folderId: String) {
        runJob {
            var ok = 0
            for ((i, uri) in uris.withIndex()) {
                _transfer.value = Transfer(uri.lastPathSegment.orEmpty(), 0, 0, i + 1, uris.size, true)
                try {
                    repo.upload(UploadSource.Content(uri), folderId) { name, done, total ->
                        _transfer.value = Transfer(name, done, total, i + 1, uris.size, true)
                    }
                    ok++
                    withContext(Dispatchers.IO) { reload() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    say(R.string.msg_upload_failed, uri.lastPathSegment.orEmpty(), friendly(e))
                }
            }
            if (ok > 0) say(R.string.msg_uploaded, ok)
        }
    }

    /** Saves a copy on the phone (Downloads/CloudNest). Viewing a file does not need this. */
    fun download(file: CloudFile) {
        runJob {
            _transfer.value = Transfer(file.name, 0, file.size, 1, 1, false)
            try {
                repo.download(file) { done, total ->
                    _transfer.value = Transfer(file.name, done, total, 1, 1, false)
                }
                say(R.string.msg_downloaded, file.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(R.string.msg_download_failed, file.name, friendly(e))
            }
        }
    }

    fun deleteFile(file: CloudFile) {
        runJob {
            val failed = repo.deleteFile(file)
            withContext(Dispatchers.IO) { reload() }
            if (failed > 0) say(R.string.msg_deleted_partial, failed) else say(R.string.msg_deleted)
        }
    }

    fun deleteFolder(folder: Folder) {
        runJob {
            val failed = repo.deleteFolder(folder.id)
            withContext(Dispatchers.IO) { reload() }
            if (failed > 0) say(R.string.msg_deleted_partial, failed) else say(R.string.msg_deleted)
        }
    }

    // ---------- viewer ----------

    fun openFile(file: CloudFile) {
        previewJob?.cancel()
        _preview.value = PreviewState(file)
        previewJob = viewModelScope.launch {
            try {
                val local = repo.preview(file) { done -> _preview.update { it?.copy(done = done) } }
                _preview.update { it?.copy(local = local, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _preview.update { it?.copy(loading = false, error = friendly(e)) }
            }
        }
    }

    fun closePreview() {
        previewJob?.cancel()
        _preview.value = null
    }

    // ---------- backup settings ----------

    private fun backupSettingsChanged(startNow: Boolean) {
        BackupScheduler.apply(getApplication(), settings)
        BackupService.sync(getApplication(), settings)
        if (startNow && settings.backupActive) BackupScheduler.runNow(getApplication(), settings)
        reloadPrefs()
    }

    fun setBackupAll(enabled: Boolean) {
        settings.backupAll = enabled
        backupSettingsChanged(enabled)
    }

    fun setAutoSaveNew(enabled: Boolean) {
        settings.autoSaveNew = enabled
        if (enabled) settings.autoSaveSince = System.currentTimeMillis()
        backupSettingsChanged(enabled)
    }

    fun setAutoDelete(enabled: Boolean) {
        settings.autoDelete = enabled
        backupSettingsChanged(enabled)
    }

    fun setDeleteDelay(hours: Int) {
        settings.deleteDelayHours = hours
        reloadPrefs()
    }

    fun setWifiOnly(enabled: Boolean) {
        settings.wifiOnly = enabled
        backupSettingsChanged(false)
    }

    fun toggleFolder(name: String) {
        val excluded = settings.excludedFolders.toMutableSet()
        if (!excluded.add(name)) excluded.remove(name)
        settings.excludedFolders = excluded
        reloadPrefs()
    }

    fun setAllFolders(include: Boolean) {
        settings.excludedFolders = if (include) emptySet() else _folders.value.toSet()
        reloadPrefs()
    }

    fun toggleCategory(category: Category) {
        val keys = settings.categoryKeys.toMutableSet()
        if (!keys.add(category.key)) {
            if (keys.size > 1) keys.remove(category.key)
        }
        settings.categoryKeys = keys
        reloadPrefs()
    }

    fun loadFolders() {
        viewModelScope.launch(Dispatchers.IO) {
            _folders.value = if (hasAllFilesAccess()) FileScanner.topLevelFolders() else emptyList()
        }
    }

    fun backupNow() {
        BackupService.sync(getApplication(), settings)
        BackupScheduler.runNow(getApplication(), settings)
        say(R.string.msg_backup_started)
    }

    fun backupIndex() {
        runJob {
            try {
                repo.backupIndex()
                settings.indexSavedAt = System.currentTimeMillis()
                reloadPrefs()
                say(R.string.msg_index_saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(R.string.msg_index_failed, friendly(e))
            }
        }
    }

    fun restoreIndex() {
        runJob {
            try {
                val count = repo.restoreIndex()
                withContext(Dispatchers.IO) { reload() }
                say(R.string.msg_index_restored, count)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(R.string.msg_index_failed, friendly(e))
            }
        }
    }

    fun refreshFreeable() {
        viewModelScope.launch(Dispatchers.IO) { loadFreeable() }
    }

    fun setThemeMode(mode: String) {
        settings.themeMode = mode
        reloadPrefs()
    }

    fun setAccent(key: String) {
        settings.accent = key
        reloadPrefs()
    }

    fun refreshStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            _storage.value = AppStorage.cacheBytes(getApplication()) to AppStorage.indexBytes(getApplication())
        }
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            AppStorage.clearCache(getApplication())
            _storage.value = AppStorage.cacheBytes(getApplication()) to AppStorage.indexBytes(getApplication())
            say(R.string.msg_cache_cleared)
        }
    }

    fun setBundleSmall(enabled: Boolean) {
        settings.bundleSmall = enabled
        reloadPrefs()
    }

    fun setChargingOnly(enabled: Boolean) {
        settings.chargingOnly = enabled
        reloadPrefs()
    }

    fun pauseBackup(hours: Int) {
        settings.pausedUntil = System.currentTimeMillis() + hours * 3_600_000L
        SyncBus.state.update { it.copy(block = Block.PAUSED) }
        reloadPrefs()
    }

    fun resumeBackup() {
        settings.pausedUntil = 0L
        SyncBus.state.update { it.copy(block = Block.NONE) }
        reloadPrefs()
        BackupService.sync(getApplication(), settings)
    }

    fun freeUpNow() {
        runJob {
            val removed = withContext(Dispatchers.IO) {
                DeviceCleaner.cleanup(getApplication(), db, settings, api, System.currentTimeMillis(), delayHours = 0)
            }
            withContext(Dispatchers.IO) {
                reload()
                loadFreeable()
            }
            say(R.string.msg_freed, removed)
        }
    }

    // ---------- app lock ----------

    fun setAppLock(enabled: Boolean) {
        settings.appLock = enabled
        if (!enabled) _locked.value = false
        reloadPrefs()
    }

    fun onAppForeground() {
        if (!settings.appLock) {
            _locked.value = false
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (firstLaunch || now - backgroundedAt > LOCK_GRACE_MS) _locked.value = true
        firstLaunch = false
    }

    fun onAppBackground() {
        backgroundedAt = SystemClock.elapsedRealtime()
    }

    fun unlock() {
        _locked.value = false
    }

    // ---------- health ----------

    fun checkTelegram() {
        viewModelScope.launch {
            _tg.value = TgCheck(running = true)
            val started = SystemClock.elapsedRealtime()
            try {
                val line = api.describe()
                val ms = SystemClock.elapsedRealtime() - started
                _tg.value = TgCheck(ok = true, detail = "$line, $ms ms")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tg.value = TgCheck(ok = false, detail = friendly(e))
            }
        }
    }

    fun scanPending() {
        viewModelScope.launch(Dispatchers.IO) {
            _pending.value = if (hasAllFilesAccess()) {
                FileScanner.scan(settings, db.backedUpKeys(), System.currentTimeMillis()).size
            } else {
                null
            }
        }
    }

    private companion object {
        const val LOCK_GRACE_MS = 30_000L
    }
}
