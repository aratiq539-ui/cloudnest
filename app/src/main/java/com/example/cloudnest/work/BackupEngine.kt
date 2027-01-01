package com.example.cloudnest.work

import com.example.cloudnest.CloudNestApp
import com.example.cloudnest.R
import com.example.cloudnest.data.BundleInput
import com.example.cloudnest.data.BundleItem
import com.example.cloudnest.data.Category
import com.example.cloudnest.data.CloudDb
import com.example.cloudnest.data.DeviceCleaner
import com.example.cloudnest.data.EmptyFileException
import com.example.cloudnest.data.FileScanner
import com.example.cloudnest.data.MediaStoreSource
import com.example.cloudnest.data.UploadSource
import com.example.cloudnest.data.guessMime
import com.example.cloudnest.data.hasAllFilesAccess
import com.example.cloudnest.data.hasMediaPermission
import com.example.cloudnest.net.TelegramException
import com.example.cloudnest.ui.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object BackupEngine {

    const val BACKUP_FOLDER = "Phone backup"
    private const val BATCH_SINGLE = 25
    private const val BATCH_BUNDLED = 400
    private const val PARALLEL = 3
    private const val SMALL_MAX = 8L * 1024 * 1024
    private const val MAX_ENTRIES = 300
    private const val BUNDLE_MARGIN = 1L * 1024 * 1024
    private const val MAX_CONSECUTIVE_FAILURES = 5

    private val lock = Mutex()

    data class Outcome(
        val uploaded: Int = 0,
        val failed: Int = 0,
        val deleted: Int = 0,
        val skipped: Boolean = false,
        val stopped: Boolean = false,
        val fatal: Boolean = false,
    )

    private data class Task(
        val key: String,
        val source: UploadSource,
        val dir: String,
        val path: String,
        val size: Long,
        val mtime: Long,
        val label: String,
    )

    private sealed interface Work {
        class Single(val task: Task) : Work
        class Bundle(val tasks: List<Task>) : Work
    }

    suspend fun run(
        app: CloudNestApp,
        force: Boolean,
        progress: suspend (label: String, index: Int, total: Int) -> Unit,
        shouldStop: () -> Boolean,
    ): Outcome {
        if (!lock.tryLock()) return Outcome(skipped = true)
        try {
            return execute(app, force, progress, shouldStop)
        } finally {
            lock.unlock()
            SyncBus.state.update { it.copy(running = false, label = "", index = 0, total = 0) }
        }
    }

    private suspend fun execute(
        app: CloudNestApp,
        force: Boolean,
        progress: suspend (String, Int, Int) -> Unit,
        shouldStop: () -> Boolean,
    ): Outcome {
        val settings = app.settings
        val db = app.db
        if (!settings.isConfigured || !settings.backupActive) return Outcome(skipped = true)

        val block = BackupPolicy.blockReason(app, settings, force)
        if (block != Block.NONE) {
            SyncBus.state.update { it.copy(block = block) }
            return Outcome(skipped = true)
        }

        val fullAccess = hasAllFilesAccess()
        SyncBus.state.update {
            it.copy(running = true, block = Block.NONE, label = "", index = 0, total = 0, startedAt = System.currentTimeMillis())
        }

        val attempted = ConcurrentHashMap.newKeySet<String>()
        val uploaded = AtomicInteger()
        val uploadedBytes = AtomicLong()
        val failed = AtomicInteger()
        val consecutive = AtomicInteger()
        val remaining = AtomicInteger()
        val fatal = AtomicBoolean(false)
        val stopped = AtomicBoolean(false)
        val folderLock = Mutex()
        val semaphore = Semaphore(PARALLEL)
        val bundling = settings.bundleSmall

        suspend fun folderFor(dir: String): String = folderLock.withLock { ensureFolders(db, dir) }

        suspend fun handle(work: Work, total: Int) {
            if (fatal.get() || stopped.get()) return
            if (shouldStop()) {
                stopped.set(true)
                return
            }
            val blockNow = BackupPolicy.blockReason(app, settings, force)
            if (blockNow != Block.NONE) {
                SyncBus.state.update { it.copy(block = blockNow) }
                stopped.set(true)
                return
            }
            val tasks = when (work) {
                is Work.Single -> listOf(work.task)
                is Work.Bundle -> work.tasks
            }
            val label = if (tasks.size > 1) "${tasks[0].label} +${tasks.size - 1}" else tasks[0].label
            val index = uploaded.get() + failed.get() + 1
            progress(label, index, total)
            SyncBus.state.update { it.copy(label = label, index = index, total = total, pending = remaining.get()) }
            tasks.forEach { attempted.add(it.key) }
            try {
                when (work) {
                    is Work.Single -> {
                        val task = work.task
                        val file = app.repo.upload(task.source, folderFor(task.dir)) { _, _, _ -> }
                        db.markBackedUp(task.key, file.id, task.path, task.size, task.mtime)
                        uploaded.incrementAndGet()
                        uploadedBytes.addAndGet(task.size)
                    }

                    is Work.Bundle -> {
                        val items = work.tasks.map { BundleItem(inputOf(it), folderFor(it.dir)) }
                        val files = app.repo.uploadBundle(items)
                        work.tasks.forEachIndexed { i, t -> db.markBackedUp(t.key, files[i].id, t.path, t.size, t.mtime) }
                        uploaded.addAndGet(work.tasks.size)
                        uploadedBytes.addAndGet(work.tasks.sumOf { it.size })
                    }
                }
                consecutive.set(0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: EmptyFileException) {
                val t = tasks[0]
                db.markBackedUp(t.key, "", t.path, t.size, t.mtime)
            } catch (e: TelegramException) {
                settings.lastError = e.message.orEmpty()
                if (e.code == 401 || e.code == 403) {
                    fatal.set(true)
                } else {
                    failed.addAndGet(tasks.size)
                    consecutive.incrementAndGet()
                }
            } catch (e: Exception) {
                settings.lastError = e.message ?: e.javaClass.simpleName
                failed.addAndGet(tasks.size)
                consecutive.incrementAndGet()
            }
            remaining.set(maxOf(0, remaining.get() - tasks.size))
            if (consecutive.get() >= MAX_CONSECUTIVE_FAILURES) stopped.set(true)
        }

        // Rescanning after every batch lets brand-new files jump to the front of a long queue.
        while (!fatal.get() && !stopped.get()) {
            val tasks = buildTasks(app, fullAccess, db.backedUpKeys(), attempted)
            remaining.set(tasks.size)
            if (tasks.isEmpty()) break
            val total = uploaded.get() + failed.get() + tasks.size
            SyncBus.state.update { it.copy(pending = tasks.size, total = total) }
            val works = plan(tasks.take(if (bundling) BATCH_BUNDLED else BATCH_SINGLE), bundling, app.api.bundleBytes)
            coroutineScope {
                works.map { work -> async { semaphore.withPermit { handle(work, total) } } }.awaitAll()
            }
        }

        if (!fatal.get() && (uploaded.get() > 0 || db.latestUploadAt() > settings.indexSavedAt)) {
            try {
                app.repo.backupIndex()
                settings.indexSavedAt = System.currentTimeMillis()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                settings.lastError = e.message ?: e.javaClass.simpleName
            }
        }

        var deleted = 0
        if (!fatal.get() && settings.autoDelete && fullAccess) {
            deleted = DeviceCleaner.cleanup(app, db, settings, app.api, System.currentTimeMillis())
        }
        val finished = !fatal.get() && !stopped.get() && remaining.get() == 0
        if (deleted > 0) {
            Notifier.freed(app, deleted)
        } else if (finished && uploaded.get() > 0 && !settings.autoDelete && fullAccess) {
            val (count, bytes) = DeviceCleaner.freeable(db, settings, System.currentTimeMillis())
            if (count > 0) Notifier.backupDone(app, count, bytes)
        }

        if (uploaded.get() > 0) {
            db.logEvent("upload", app.getString(R.string.act_uploaded, uploaded.get(), formatSize(uploadedBytes.get())))
        }
        if (failed.get() > 0 || fatal.get()) {
            db.logEvent("error", settings.lastError.ifBlank { app.getString(R.string.act_failed, failed.get()) })
        }
        if (failed.get() == 0 && !fatal.get() && !stopped.get()) settings.lastError = ""
        settings.lastBackupAt = System.currentTimeMillis()
        settings.pendingCount = remaining.get()
        SyncBus.state.update { it.copy(pending = remaining.get(), failed = failed.get()) }
        return Outcome(uploaded.get(), failed.get(), deleted, stopped = stopped.get(), fatal = fatal.get())
    }

    private fun isSmall(task: Task): Boolean =
        task.source is UploadSource.Local && task.size in 1 until SMALL_MAX &&
            Category.of(task.label, guessMime(task.label)) != Category.VIDEO

    /** Groups small files into bundles; everything else is sent on its own. */
    private fun plan(tasks: List<Task>, bundling: Boolean, bundleBytes: Long): List<Work> {
        if (!bundling) return tasks.map { Work.Single(it) }
        val out = ArrayList<Work>()
        var group = ArrayList<Task>()
        var groupBytes = 0L

        fun flush() {
            if (group.size >= 2) out.add(Work.Bundle(group)) else group.forEach { out.add(Work.Single(it)) }
            group = ArrayList()
            groupBytes = 0L
        }

        for (task in tasks) {
            if (!isSmall(task)) {
                out.add(Work.Single(task))
                continue
            }
            if (group.isNotEmpty() && (groupBytes + task.size > bundleBytes - BUNDLE_MARGIN || group.size >= MAX_ENTRIES)) {
                flush()
            }
            group.add(task)
            groupBytes += task.size
        }
        flush()
        return out
    }

    private fun inputOf(task: Task): BundleInput {
        val file = (task.source as UploadSource.Local).file
        val mime = guessMime(file.name)
        return BundleInput(file, task.size, task.mtime, file.name, mime, Category.of(file.name, mime))
    }

    private fun buildTasks(
        app: CloudNestApp,
        fullAccess: Boolean,
        done: Set<String>,
        attempted: Set<String>,
    ): List<Task> {
        val all = when {
            fullAccess -> FileScanner.scan(app.settings, done, System.currentTimeMillis()).map {
                Task(it.key, UploadSource.Local(it.file), it.relativeDir, it.file.path, it.size, it.mtime, it.file.name)
            }

            hasMediaPermission(app) -> mediaTasks(app, done)
            else -> emptyList()
        }
        return if (attempted.isEmpty()) all else all.filter { it.key !in attempted }
    }

    private fun mediaTasks(app: CloudNestApp, done: Set<String>): List<Task> {
        val settings = app.settings
        val since = if (settings.backupAll) 0L else settings.autoSaveSince
        val categories = settings.enabledCategories()
        return MediaStoreSource.query(app)
            .filter { it.key !in done && it.takenAt >= since }
            .filter { (if (it.isVideo) Category.VIDEO else Category.PHOTO) in categories }
            .map { Task(it.key, UploadSource.Content(it.uri), it.bucket, "", 0L, it.takenAt, it.name) }
    }

    private fun ensureFolders(db: CloudDb, dir: String): String {
        var parent = db.findOrCreateFolder(CloudDb.ROOT, BACKUP_FOLDER)
        dir.split('/').filter { it.isNotBlank() }.forEach { parent = db.findOrCreateFolder(parent, it) }
        return parent
    }
}
