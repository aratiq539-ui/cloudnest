package com.arx.cloudnest

import android.Manifest
import android.app.AlertDialog
import android.app.ProgressDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.content.pm.PackageManager as PM
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.os.StatFs
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import java.io.File
import java.security.MessageDigest
import java.text.DecimalFormat
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: CloudNestPrefs
    private lateinit var log: ActivityLog
    private lateinit var vault: LocalVault
    private lateinit var status: TextView
    private lateinit var panel: TextView
    private lateinit var selectedLabel: TextView
    private lateinit var search: EditText
    private val selected = mutableListOf<Uri>()
    private var restoreFile: File? = null
    private lateinit var secure: SecureStore
    private lateinit var crm: CrmStore
    private lateinit var engine: CloudBackupEngine
    private val bg = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cloudChatId: Long = 0L
    private var openChatId: Long = 0L
    private var tdlibClient: TdlibClient? = null
    private var tdlibSavedChatId: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = CloudNestPrefs(this)
        applyTheme(prefs.theme())
        setContentView(R.layout.activity_main)

        log = ActivityLog(this)
        vault = LocalVault(this)
        secure = SecureStore(this)
        crm = CrmStore(this)
        engine = CloudBackupEngine(this)
        cloudChatId = crm.settingLong(CrmStore.S_CLOUD_CHAT_ID, 0L)
        status = findViewById(R.id.connectionStatus)
        panel = findViewById(R.id.sectionContent)
        selectedLabel = findViewById(R.id.selectedFilesText)
        search = findViewById(R.id.searchInput)

        mapOf(
            R.id.btnHome to "Home",
            R.id.btnFiles to "Files",
            R.id.btnBackup to "Backup",
            R.id.btnHistory to "History",
            R.id.btnSettings to "Settings"
        ).forEach { (id, section) ->
            findViewById<Button>(id).setOnClickListener { showSection(section) }
        }

        findViewById<Button>(R.id.btnChooseFiles).setOnClickListener { chooseFiles() }
        findViewById<Button>(R.id.btnSearch).setOnClickListener { searchFiles() }
        findViewById<Button>(R.id.btnCategories).setOnClickListener { categories() }
        findViewById<Button>(R.id.btnStorage).setOnClickListener { storage() }
        findViewById<Button>(R.id.btnNetwork).setOnClickListener { network() }
        findViewById<Button>(R.id.btnPreview).setOnClickListener { preview() }
        findViewById<Button>(R.id.btnProtect).setOnClickListener { protect() }
        findViewById<Button>(R.id.btnDuplicates).setOnClickListener { duplicates() }
        findViewById<Button>(R.id.btnLarge).setOnClickListener { largeFiles() }
        findViewById<Button>(R.id.btnVaultBackup).setOnClickListener { localBackup() }
        findViewById<Button>(R.id.btnRestore).setOnClickListener { restore() }
        findViewById<Button>(R.id.btnLog).setOnClickListener { panel.text = log.read() }
        findViewById<Button>(R.id.btnSetup).setOnClickListener { setup() }
        findViewById<Button>(R.id.btnBiometric).setOnClickListener { biometric() }
        findViewById<Button>(R.id.btnTheme).setOnClickListener { toggleTheme() }
        findViewById<Button>(R.id.btnNotify).setOnClickListener { notification() }
        findViewById<Button>(R.id.btnTelegram).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org/apps")))
        }
        findViewById<Button>(R.id.btnTgConnect).setOnClickListener { connectTelegramBot() }
        findViewById<Button>(R.id.btnTgProfile).setOnClickListener { telegramProfile() }
        findViewById<Button>(R.id.btnCloudChat).setOnClickListener { pickCloudChat() }
        findViewById<Button>(R.id.btnCloudUpload).setOnClickListener { cloudUploadSelected() }
        findViewById<Button>(R.id.btnCloudList).setOnClickListener { panel.text = engine.manifestText() }
        findViewById<Button>(R.id.btnDeleteLocal).setOnClickListener { toggleDeleteAfterUpload() }
        findViewById<Button>(R.id.btnInbox).setOnClickListener { syncInbox(false) }
        findViewById<Button>(R.id.btnChatOpen).setOnClickListener { openChatConversation() }
        findViewById<Button>(R.id.btnReply).setOnClickListener { manualReply() }
        findViewById<Button>(R.id.btnAiReply).setOnClickListener { aiReplyForOpenChat() }
        findViewById<Button>(R.id.btnAiAuto).setOnClickListener { toggleAutoReply() }
        findViewById<Button>(R.id.btnAiMemory).setOnClickListener { showContactMemory() }
        findViewById<Button>(R.id.btnAiTags).setOnClickListener { suggestContactTags() }
        findViewById<Button>(R.id.btnVoiceSend).setOnClickListener { voiceReplyForOpenChat() }
        findViewById<Button>(R.id.btnEmoji).setOnClickListener { emojiPicker() }
        findViewById<Button>(R.id.btnAiSettings).setOnClickListener { aiSettingsDialog() }
        findViewById<Button>(R.id.btnTgAccountLogin).setOnClickListener { telegramAccountLoginDialog() }
        findViewById<Button>(R.id.btnHealth).setOnClickListener { showHealthAndPermissions() }
        findViewById<Button>(R.id.btnAllFiles).setOnClickListener { requestAllFilesAccess() }
        findViewById<Button>(R.id.btnMediaPerms).setOnClickListener { requestMediaPermissions() }
        findViewById<Button>(R.id.btnScanDevice).setOnClickListener { scanDeviceFiles() }
        findViewById<Button>(R.id.btnAutoBackup).setOnClickListener { toggleAutoBackup() }
        findViewById<Button>(R.id.btnBackupAll).setOnClickListener { backupAllPending() }
        findViewById<Button>(R.id.btnBattery).setOnClickListener { requestUnrestrictedBattery() }
        findViewById<Button>(R.id.btnAppSettings).setOnClickListener { openAppSettings() }
        findViewById<Button>(R.id.btnTdlibLogin).setOnClickListener { tdlibLoginDialog() }
        findViewById<Button>(R.id.btnTdlibCode).setOnClickListener { tdlibCodeDialog() }
        findViewById<Button>(R.id.btnTdlibUpload).setOnClickListener { tdlibUploadSelected() }
        findViewById<Button>(R.id.btnTdlibStatus).setOnClickListener { tdlibStatus() }
        findViewById<Button>(R.id.btnInboxAutoToggle).setOnClickListener { toggleInboxAutomation() }
        findViewById<Button>(R.id.btnInboxAutoRun).setOnClickListener { runInboxAutomationNow() }
        findViewById<Button>(R.id.btnLeadPipeline).setOnClickListener { panel.text = InboxAutomationEngine(this).pipelineText() }
        findViewById<Button>(R.id.btnAutomationSettings).setOnClickListener { automationSettingsDialog() }
        findViewById<Button>(R.id.btnBroadcastQueue).setOnClickListener { queueBroadcastDialog() }
        findViewById<Button>(R.id.btnAutomationStatus).setOnClickListener { showAutomationStatus() }

        prefs.selected().forEach { value -> runCatching { selected.add(Uri.parse(value)) } }
        refresh()
        showSection("Home")
    }

    private fun applyTheme(theme: String) {
        AppCompatDelegate.setDefaultNightMode(
            if (theme == "light") AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        )
    }

    private fun toggleTheme() {
        val next = if (prefs.theme() == "dark") "light" else "dark"
        prefs.setTheme(next)
        applyTheme(next)
        recreate()
    }

    private fun showSection(section: String) {
        panel.text = when (section) {
            "Home" -> "CloudNest 2.2.0\n\nSelected files: ${selected.size}\nEncrypted local backups: ${vault.items().size}\nLocal vault size: ${formatBytes(vault.totalBytes())}\nTelegram Bot: ${if (secure.has(SecureStore.KEY_BOT_TOKEN)) "Connected" else "Not connected"}\n\nLocal encrypted backup and restore are available."
            "Files" -> "File workspace\nSelect files, search names, preview supported formats, check duplicates and review large files."
            "Backup" -> "Backup center\nCategory approval: ${prefs.approved().size}/${CloudNestPrefs.categories.size}\nEncrypted local vault: Ready\nTelegram cloud transfer: Not connected in this build."
            "History" -> log.read()
            else -> "Settings\nTheme: ${prefs.theme()}\nProtected files: ${prefs.protectedUris().size}\nSecurity: Android Keystore AES-GCM local vault."
        }
        status.text = "Telegram cloud: Not connected · Local vault ready"
    }

    private fun chooseFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, PICK)
    }

    @Deprecated("Legacy result bridge retained for broad AndroidIDE compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return

        if (requestCode == PICK) {
            data.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) addUri(clip.getItemAt(index).uri)
            } ?: data.data?.let { addUri(it) }
            prefs.saveSelected(selected.map { it.toString() }.toSet())
            refresh()
            log.add("Selected ${selected.size} file(s)")
        } else if (requestCode == SAVE_RESTORE && data.data != null) {
            try {
                val file = restoreFile ?: return
                contentResolver.openOutputStream(data.data!!)?.use { output -> vault.restore(file, output) }
                    ?: error("Cannot create destination file")
                log.add("Restored ${file.name}")
                toast("Restore completed")
            } catch (error: Exception) {
                log.add("Restore failed: ${error.javaClass.simpleName}")
                toast("Restore failed: ${error.message ?: "Unknown error"}")
            }
        }
    }

    private fun addUri(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (!selected.contains(uri)) selected.add(uri)
    }

    private fun name(uri: Uri): String {
        var displayName = uri.lastPathSegment ?: "file"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0) displayName = cursor.getString(column) ?: displayName
            }
        }
        return displayName
    }

    private fun size(uri: Uri): Long {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (column >= 0 && !cursor.isNull(column)) return cursor.getLong(column)
            }
        }
        return -1L
    }

    private fun categoryOf(uri: Uri): String {
        val displayName = name(uri).lowercase()
        val mime = contentResolver.getType(uri).orEmpty().lowercase()
        return when {
            displayName.contains("screenshot") || displayName.contains("screen_shot") -> "Screenshots"
            mime.startsWith("image/") -> "Photos"
            mime.startsWith("video/") -> "Videos"
            mime.startsWith("audio/") -> "Audio"
            uri.toString().contains("downloads", ignoreCase = true) -> "Downloaded files"
            mime.startsWith("text/") || mime.contains("pdf") || mime.contains("document") ||
                mime.contains("spreadsheet") || mime.contains("presentation") -> "Documents"
            else -> "Documents"
        }
    }

    private fun refresh() {
        selectedLabel.text = if (selected.isEmpty()) {
            "No files selected"
        } else {
            selected.takeLast(12).joinToString("\n") { uri ->
                val fileSize = size(uri).takeIf { it >= 0 }?.let(::formatBytes) ?: "Size unavailable"
                "• ${name(uri)}  ·  ${categoryOf(uri)}  ·  $fileSize"
            }
        }
    }

    private fun searchFiles() {
        val query = search.text.toString().trim()
        if (query.isBlank()) {
            toast("Enter a filename")
            return
        }
        val matches = selected.filter { name(it).contains(query, ignoreCase = true) }
        panel.text = if (matches.isEmpty()) "No matches" else matches.joinToString("\n") { name(it) }
    }

    private fun categories() {
        val items = CloudNestPrefs.categories.toTypedArray()
        val approved = prefs.approved()
        val checked = BooleanArray(items.size) { approved.contains(items[it]) }
        AlertDialog.Builder(this)
            .setTitle("Backup category approval")
            .setMultiChoiceItems(items, checked) { _, index, value -> checked[index] = value }
            .setPositiveButton("Save") { _, _ ->
                prefs.saveApproved(items.indices.filter { checked[it] }.map { items[it] }.toSet())
                log.add("Backup category approval updated")
                toast("Category policy saved")
                showSection("Backup")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun storage() {
        val stats = StatFs(Environment.getDataDirectory().path)
        val total = stats.blockCountLong * stats.blockSizeLong
        val free = stats.availableBlocksLong * stats.blockSizeLong
        val decimal = DecimalFormat("#,##0.0")
        panel.text = "Device storage\nTotal: ${decimal.format(total / 1e9)} GB\nUsed: ${decimal.format((total - free) / 1e9)} GB\nAvailable: ${decimal.format(free / 1e9)} GB\n\nCloudNest encrypted local vault: ${vault.items().size} backup(s), ${formatBytes(vault.totalBytes())}"
    }

    private fun network() {
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.activeNetwork?.let(manager::getNetworkCapabilities)
        val transport = when {
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile data"
            else -> "Disconnected / other"
        }
        val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        panel.text = "Network monitor\nTransport: $transport\nInternet validated by Android: $validated\n\nA validated connection does not confirm Telegram service availability."
    }

    private fun preview() {
        val uri = selected.lastOrNull() ?: run {
            toast("Select a file first")
            return
        }
        runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(viewIntent, "Preview file"))
        }.onFailure { toast("No compatible viewer is installed") }
    }

    private fun protect() {
        val uri = selected.lastOrNull() ?: run {
            toast("Select a file first")
            return
        }
        prefs.protect(uri.toString())
        log.add("Protected file: ${name(uri)}")
        toast("File added to protected list")
    }

    private fun sha256(uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = contentResolver.openInputStream(uri) ?: error("Cannot read ${name(uri)}")
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun duplicates() {
        val snapshot = selected.toList()
        if (snapshot.size < 2) {
            toast("Select at least two files")
            return
        }
        panel.text = "Checking selected files for duplicate content…"
        Thread {
            val result = runCatching {
                snapshot.filter { size(it) >= 0L }
                    .groupBy { "${size(it)}:${sha256(it)}" }
                    .values.filter { group -> group.size > 1 }
            }
            runOnUiThread {
                panel.text = result.fold(
                    onSuccess = { groups ->
                        if (groups.isEmpty()) "No duplicate files found among selected items."
                        else groups.joinToString("\n\n") { group -> group.joinToString("\n") { name(it) } }
                    },
                    onFailure = { "Duplicate scan could not finish: ${it.message ?: "file access error"}" }
                )
            }
        }.start()
    }

    private fun largeFiles() {
        val files = selected.filter { size(it) >= 100L * 1024 * 1024 }
        panel.text = if (files.isEmpty()) {
            "No selected file is larger than 100 MB."
        } else {
            files.joinToString("\n") { "${name(it)} — ${formatBytes(size(it))}" }
        }
    }

    private fun localBackup() {
        val uri = selected.lastOrNull() ?: run {
            toast("Select a file first")
            return
        }
        val category = categoryOf(uri)
        if (!prefs.approved().contains(category)) {
            toast("Approve the $category category first")
            return
        }
        try {
            val file = vault.backup(uri, name(uri))
            if (!vault.verify(file)) {
                file.delete()
                error("Encrypted backup verification failed; incomplete backup was removed")
            }
            log.add("Encrypted local backup created and verified: ${file.name}")
            AlertDialog.Builder(this)
                .setTitle("Local backup verified")
                .setMessage("An encrypted copy was created in CloudNest private storage and verified. The original file was not deleted. This is not a Telegram cloud backup.")
                .setPositiveButton("OK", null)
                .show()
        } catch (error: Exception) {
            log.add("Local backup failed: ${error.javaClass.simpleName}")
            toast("Backup failed: ${error.message ?: "Unknown error"}")
        }
    }

    private fun restore() {
        val items = vault.items()
        if (items.isEmpty()) {
            toast("No local encrypted backups")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Choose encrypted backup to restore")
            .setItems(items.map { it.name }.toTypedArray()) { _, index ->
                restoreFile = items[index]
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_TITLE, items[index].name.removeSuffix(".cnv"))
                }
                startActivityForResult(intent, SAVE_RESTORE)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setup() {
        AlertDialog.Builder(this)
            .setTitle("CloudNest setup guide")
            .setMessage(
                "1. Choose files using Android's file picker.\n" +
                    "2. Approve the file categories you want to include.\n" +
                    "3. Create an encrypted local backup and confirm verification.\n" +
                    "4. Restore a test copy to a different location.\n\n" +
                    "Telegram account sign-in and cloud transfer are not enabled in this build. " +
                    "Original files are never automatically deleted."
            )
            .setPositiveButton("Open Telegram developer portal") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org/apps")))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun biometric() {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            toast("Biometric or device credential authentication is unavailable")
            return
        }
        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                toast("Authentication successful")
                log.add("Biometric/device credential authentication succeeded")
            }

            override fun onAuthenticationError(errorCode: Int, errorString: CharSequence) {
                toast(errorString.toString())
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("CloudNest security check")
                .setSubtitle("Verify your identity")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }

    private fun notification() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            toast("Allow notifications, then tap the test button again")
            return
        }

        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel("cn_status", "CloudNest status", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val builder = android.app.Notification.Builder(this, "cn_status")
        manager.notify(
            132,
            builder.setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("CloudNest")
                .setContentText("Test notification only; no cloud upload is running")
                .build()
        )
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = 0
        while (value >= 1024.0 && index < units.lastIndex) {
            value /= 1024.0
            index++
        }
        return "${DecimalFormat("#,##0.0").format(value)} ${units[index]}"
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }


    // ================= Telegram Bot + Cloud Backup =================
    private fun tgClient(): TelegramBotClient? {
        val token = secure.get(SecureStore.KEY_BOT_TOKEN).trim()
        if (token.isBlank()) { toast("Connect Telegram first (BotFather token)"); return null }
        return TelegramBotClient(token)
    }

    private fun connectTelegramBot() {
        val input = EditText(this).apply { hint = "Bot token from @BotFather e.g. 123456:ABC..." }
        AlertDialog.Builder(this).setTitle("Connect Telegram (Bot API)")
            .setMessage("1) Open Telegram, message @BotFather, /newbot, copy token.\n2) Start your bot (send /start to it).\n3) Paste token here. It is encrypted on this device.\n\nNote: A bot cannot read your personal Saved Messages. Personal-account login (TDLib) settings are separate below.")
            .setView(input)
            .setPositiveButton("Save & test") { _, _ ->
                val token = input.text.toString().trim()
                if (token.isBlank()) { toast("Token is empty"); return@setPositiveButton }
                secure.put(SecureStore.KEY_BOT_TOKEN, token)
                bg.execute {
                    val ok = runCatching {
                        val me = TelegramBotClient(token).getMe()
                        crm.setSetting(CrmStore.S_BOT_USERNAME, me.username)
                        if (cloudChatId == 0L && me.id != 0L) { /* chat id is set when bot receives a message / via inbox */ }
                        mainHandler.post { toast("Connected as @${me.username} (${me.displayName})"); log.add("Telegram bot connected: @${me.username}"); showSection("Home") }
                        true
                    }.getOrDefault(false)
                    if (!ok) mainHandler.post { toast("Connection failed. Check token and internet.") }
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun telegramProfile() {
        val client = tgClient() ?: return
        panel.text = "Loading Telegram profile…"
        bg.execute {
            val text = runCatching {
                val me = client.getMe()
                "Telegram Bot profile\nName: ${me.displayName}\nUsername: @${me.username}\nID: ${me.id}\n\n" +
                "Cloud chat ID: ${if (cloudChatId != 0L) cloudChatId else "not set — open Inbox sync once, or tap 'Choose cloud chat'"}\n" +
                "Bot URL: https://t.me/${me.username}"
            }.getOrElse { "Profile error: ${it.message}" }
            mainHandler.post { panel.text = text }
        }
    }

    private fun pickCloudChat() {
        val client = tgClient() ?: return
        panel.text = "Syncing inbox to find chats…"
        bg.execute {
            runCatching { syncInboxInternal(client, false) }
            mainHandler.post {
                val contacts = crm.contacts()
                if (contacts.isEmpty()) { panel.text = "No chats yet. Send /start to your bot in Telegram first, then tap Inbox sync."; return@post }
                val names = contacts.map { c -> "${c.name.ifBlank { c.chatType }} (@${c.username}) — ${c.chatId}" }.toTypedArray()
                AlertDialog.Builder(this).setTitle("Choose cloud backup chat")
                    .setItems(names) { _, idx ->
                        cloudChatId = contacts[idx].chatId
                        crm.setSettingLong(CrmStore.S_CLOUD_CHAT_ID, cloudChatId)
                        toast("Cloud chat set: ${contacts[idx].name}")
                        log.add("Cloud chat set to ${contacts[idx].chatId}")
                    }.setNegativeButton("Cancel", null).show()
            }
        }
    }

    private fun cloudUploadSelected() {
        val client = tgClient() ?: return
        if (cloudChatId == 0L) { toast("Choose a cloud chat first"); pickCloudChat(); return }
        if (selected.isEmpty()) { toast("Select files first"); return }
        val snapshot = selected.toList()
        val dialog = ProgressDialog(this).apply { setTitle("Uploading to Telegram…"); setProgressStyle(ProgressDialog.STYLE_HORIZONTAL); setCancelable(false); show() }
        bg.execute {
            var uploaded = 0; var failed = 0; var deleted = 0
            for (uri in snapshot) {
                try {
                    val entry = engine.uploadOne(client, cloudChatId, uri, name(uri), categoryOf(uri)) { sent, total ->
                        mainHandler.post { dialog.max = 100; dialog.progress = if (total > 0) (sent * 100 / total).toInt() else 0; dialog.setMessage("Uploading ${name(uri)}") }
                    }
                    uploaded++
                    if (crm.settingBool(CrmStore.S_DELETE_AFTER_UPLOAD, false)) {
                        if (engine.deleteOriginal(uri)) {
                            deleted++
                            crm.updateContact(0L) { } // no-op keep
                            val list = crm.manifest(); list.firstOrNull { it.id == entry.id }?.deletedLocal = true; crm.saveManifest(list)
                            log.add("Deleted local original after verified cloud upload: ${entry.originalName}")
                        }
                    }
                    log.add("Cloud uploaded & verified: ${entry.originalName} (msg ${entry.telegramMessageId})")
                } catch (e: Exception) {
                    failed++; log.add("Cloud upload failed: ${name(uri)}: ${e.message}")
                }
            }
            mainHandler.post {
                dialog.dismiss()
                toast("Cloud upload done: $uploaded ok, $failed failed, $deleted local deleted")
                panel.text = engine.manifestText()
            }
        }
    }

    private fun toggleDeleteAfterUpload() {
        val cur = crm.settingBool(CrmStore.S_DELETE_AFTER_UPLOAD, false)
        AlertDialog.Builder(this).setTitle("Delete local file after cloud upload?")
            .setMessage("Current: ${if (cur) "ON" else "OFF"}\n\nWhen ON, after a file is uploaded AND verified in Telegram, CloudNest will try to delete the device original (SAF permission required). Files are never deleted before verification.")
            .setPositiveButton("Turn ${if (cur) "OFF" else "ON"}") { _, _ ->
                crm.setSettingBool(CrmStore.S_DELETE_AFTER_UPLOAD, !cur)
                toast("Delete-after-upload ${if (!cur) "ON" else "OFF"}")
            }.setNegativeButton("Cancel", null).show()
    }

    // ================= Inbox / CRM / AI =================
    private fun syncInbox(autoReply: Boolean) {
        val client = tgClient() ?: return
        panel.text = "Syncing Telegram inbox…"
        bg.execute {
            val result = runCatching { syncInboxInternal(client, autoReply) }
            mainHandler.post {
                result.onSuccess { count ->
                    panel.text = "Inbox synced. $count new message(s).\n\n" + inboxSummary()
                    if (crm.settingBool(CrmStore.S_AUTO_REPLY, false)) syncInboxInternalAi(client)
                }.onFailure { panel.text = "Inbox sync failed: ${it.message}" }
            }
        }
    }

    private fun syncInboxInternalAi(client: TelegramBotClient) { /* handled inside sync when autoReply=true */ }

    private fun syncInboxInternal(client: TelegramBotClient, autoReply: Boolean): Int {
        var offset = crm.settingLong(CrmStore.S_LAST_UPDATE_ID, 0L)
        val updates = client.getUpdates(offset)
        var count = 0
        for (u in updates) {
            if (u.updateId >= offset) offset = u.updateId + 1
            val msg = u.message ?: continue
            val from = msg.from
            val contact = CrmContact(chatId = msg.chat.id, userId = from?.id ?: 0,
                name = msg.chat.title.ifBlank { from?.displayName.orEmpty() }, username = msg.chat.username.ifBlank { from?.username.orEmpty() },
                chatType = msg.chat.type, lastMessageAt = msg.date * 1000,
                lastPreview = msg.text.ifBlank { msg.caption }.ifBlank { "[${msg.kindLabel()}]" })
            crm.upsertContact(contact)
            if (cloudChatId == 0L && msg.chat.type == "private") { cloudChatId = msg.chat.id; crm.setSettingLong(CrmStore.S_CLOUD_CHAT_ID, cloudChatId) }
            val kind = when { msg.voiceFileId.isNotBlank() -> "voice"; msg.audioFileId.isNotBlank() -> "audio"; msg.documentFileId.isNotBlank() -> "document"; msg.photoFileId.isNotBlank() -> "photo"; else -> "text" }
            val fileId = listOf(msg.voiceFileId, msg.audioFileId, msg.documentFileId, msg.photoFileId).firstOrNull { it.isNotBlank() }.orEmpty()
            var text = msg.text.ifBlank { msg.caption }
            // Voice/audio: download and (if AI configured) transcribe into CRM text.
            if ((kind == "voice" || kind == "audio") && fileId.isNotBlank()) {
                runCatching {
                    val f = File(crm.mediaDir(), "voice_${msg.messageId}.ogg")
                    client.downloadToFile(fileId, f)
                    val ai = aiClientOrNull()
                    if (ai != null) {
                        val transcript = ai.transcribe(f, crm.setting(CrmStore.S_STT_MODEL, "whisper-1"))
                        if (transcript.isNotBlank()) text = transcript
                    }
                }
            }
            crm.addMessage(CrmMessage(chatId = msg.chat.id, telegramMessageId = msg.messageId, direction = "in",
                senderName = from?.displayName.orEmpty(), text = text, kind = kind, fileId = fileId,
                timestamp = if (msg.date > 0) msg.date * 1000 else System.currentTimeMillis()))
            count++
            if (autoReply && crm.settingBool(CrmStore.S_AUTO_REPLY, false)) {
                val c = crm.contacts().firstOrNull { it.chatId == msg.chat.id }
                if (c?.aiEnabled != false && text.isNotBlank()) {
                    runCatching { aiReplyInternal(client, msg.chat.id, text, msg.messageId) }
                }
            }
        }
        crm.setSettingLong(CrmStore.S_LAST_UPDATE_ID, offset)
        return count
    }

    private fun TgMessage.kindLabel(): String = when {
        voiceFileId.isNotBlank() -> "voice"; audioFileId.isNotBlank() -> "audio"; documentFileId.isNotBlank() -> "document"; photoFileId.isNotBlank() -> "photo"; else -> "file"
    }

    private fun inboxSummary(): String {
        val list = crm.contacts().sortedByDescending { it.lastMessageAt }
        if (list.isEmpty()) return "No conversations yet. Ask users to send /start to your bot."
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
        return list.joinToString("\n\n") { c ->
            "• ${c.name.ifBlank { "Chat ${c.chatId}" }} ${if (c.username.isNotBlank()) "@${c.username}" else ""} [${c.chatId}]\n  ${c.lastPreview.take(90)}\n  ${fmt.format(java.util.Date(c.lastMessageAt))} · AI=${if (c.aiEnabled) "on" else "off"} · tags=${c.tags.joinToString(",").ifBlank { "—" }}"
        }
    }

    private fun openChatConversation() {
        val contacts = crm.contacts().sortedByDescending { it.lastMessageAt }
        if (contacts.isEmpty()) { toast("Sync inbox first"); return }
        val names = contacts.map { "${it.name.ifBlank { "Chat" }} (@${it.username})" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Open conversation")
            .setItems(names) { _, idx ->
                openChatId = contacts[idx].chatId
                showConversation(openChatId)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showConversation(chatId: Long) {
        val c = crm.contacts().firstOrNull { it.chatId == chatId }
        val msgs = crm.messages(chatId).takeLast(40)
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
        panel.text = buildString {
            append("Chat: ${c?.name ?: chatId} (@${c?.username ?: ""}) [${chatId}]\n")
            if (!c?.memory.isNullOrBlank()) append("AI memory: ${c?.memory}\n")
            if (!c?.tags.isNullOrEmpty()) append("Tags: ${c?.tags?.joinToString(", ")}\n")
            append("AI auto-reply for this contact: ${if (c?.aiEnabled != false) "ON" else "OFF"}\n────────\n")
            if (msgs.isEmpty()) append("No messages stored yet.")
            msgs.forEach { m ->
                append("${fmt.format(java.util.Date(m.timestamp))} ${if (m.direction == "in") "◀" else "▶"} ${m.senderName.ifBlank { if (m.direction == "in") "User" else "Me" }}${if (m.aiGenerated) " (AI)" else ""}: ${m.text.ifBlank { "[" + m.kind + "]" }}\n")
            }
        }
    }

    private fun manualReply() {
        val client = tgClient() ?: return
        if (openChatId == 0L) { toast("Open a conversation first"); openChatConversation(); return }
        val input = EditText(this).apply { hint = "Type reply… (emoji allowed)" }
        AlertDialog.Builder(this).setTitle("Reply manually").setView(input)
            .setPositiveButton("Send") { _, _ ->
                val text = input.text.toString().trim(); if (text.isBlank()) return@setPositiveButton
                bg.execute {
                    val r = runCatching {
                        client.sendMessage(openChatId, text)
                        crm.addMessage(CrmMessage(chatId = openChatId, direction = "out", senderName = "Me", text = text, timestamp = System.currentTimeMillis()))
                        crm.upsertContact(CrmContact(chatId = openChatId, lastMessageAt = System.currentTimeMillis(), lastPreview = text))
                        true
                    }
                    mainHandler.post { toast(if (r.isSuccess) "Sent" else "Send failed: ${r.exceptionOrNull()?.message}"); if (r.isSuccess) showConversation(openChatId) }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun aiClientOrNull(): AiClient? {
        val key = secure.get(SecureStore.KEY_AI_API_KEY).trim()
        if (key.isBlank()) return null
        val base = crm.setting(CrmStore.S_AI_BASE_URL, "https://api.openai.com/v1")
        val model = crm.setting(CrmStore.S_AI_MODEL, "gpt-4o-mini")
        return AiClient(base, key, model)
    }

    private fun aiReplyInternal(client: TelegramBotClient, chatId: Long, incomingText: String, replyTo: Long): String {
        // 2.3.1: delegate to AiAgentEngine (single implementation for UI + worker).
        // Loads contact/history once here and passes them in — no repeated disk reads.
        val ai = aiClientOrNull() ?: error("AI API key not configured")
        val contact = crm.contacts().firstOrNull { it.chatId == chatId }
        val history = crm.messages(chatId)
        return AiAgentEngine(this).reply(client, ai, chatId, incomingText, replyTo, contact, history)
    }

    private fun aiReplyForOpenChat() {
        val client = tgClient() ?: return
        if (openChatId == 0L) { toast("Open a conversation first"); openChatConversation(); return }
        if (aiClientOrNull() == null) { toast("Add AI API key in AI Agent settings first"); aiSettingsDialog(); return }
        val lastIn = crm.messages(openChatId).lastOrNull { it.direction == "in" }
        if (lastIn == null || lastIn.text.isBlank()) { toast("No incoming text to reply to"); return }
        panel.text = "AI is thinking…"
        bg.execute {
            val r = runCatching { aiReplyInternal(client, openChatId, lastIn.text, lastIn.telegramMessageId) }
            mainHandler.post {
                r.onSuccess { showConversation(openChatId); toast("AI reply sent") }
                 .onFailure { panel.text = "AI reply failed: ${it.message}"; toast("AI reply failed") }
            }
        }
    }

    private fun toggleAutoReply() {
        if (openChatId != 0L) {
            val c = crm.contacts().firstOrNull { it.chatId == openChatId }
            val next = !(c?.aiEnabled ?: true)
            crm.updateContact(openChatId) { it.aiEnabled = next }
            toast("AI auto-reply for this contact: ${if (next) "ON" else "OFF"}")
            showConversation(openChatId); return
        }
        val cur = crm.settingBool(CrmStore.S_AUTO_REPLY, false)
        AlertDialog.Builder(this).setTitle("AI auto-reply (all contacts)")
            .setMessage("Global auto-reply is ${if (cur) "ON" else "OFF"}.\n\nWhen ON, tapping 'Inbox sync + AI auto-reply' will generate and send AI replies. Per-contact ON/OFF above overrides this. Always review before using with real customers.")
            .setPositiveButton("Turn ${if (cur) "OFF" else "ON"}") { _, _ -> crm.setSettingBool(CrmStore.S_AUTO_REPLY, !cur); toast("Global auto-reply ${if (!cur) "ON" else "OFF"}") }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showContactMemory() {
        if (openChatId == 0L) { toast("Open a conversation first"); openChatConversation(); return }
        val c = crm.contacts().firstOrNull { it.chatId == openChatId }
        panel.text = "Contact memory\nName: ${c?.name}\nUsername: @${c?.username}\nTags: ${c?.tags?.joinToString(", ")}\nNotes: ${c?.notes}\n\n${c?.memory?.ifBlank { "No AI memory yet. Use 'AI generate reply' once." } ?: "—"}"
    }

    private fun suggestContactTags() {
        if (openChatId == 0L) { toast("Open a conversation first"); openChatConversation(); return }
        val ai = aiClientOrNull() ?: run { toast("Add AI API key first"); return }
        bg.execute {
            val r = runCatching {
                val c = crm.contacts().firstOrNull { it.chatId == openChatId }
                val transcript = crm.messages(openChatId).takeLast(20).joinToString("\n") { "${it.senderName}: ${it.text}" }
                val tags = ai.suggestTags(c?.memory.orEmpty(), transcript)
                if (tags.isNotEmpty()) crm.updateContact(openChatId) { it.tags = tags.toMutableList() }
                tags
            }
            mainHandler.post { r.onSuccess { toast("Tags: ${it.joinToString(", ")}"); showConversation(openChatId) }.onFailure { toast("Tag suggestion failed: ${it.message}") } }
        }
    }

    private fun voiceReplyForOpenChat() {
        val client = tgClient() ?: return
        if (openChatId == 0L) { toast("Open a conversation first"); openChatConversation(); return }
        val ai = aiClientOrNull() ?: run { toast("Add AI API key first"); return }
        val lastOut = crm.messages(openChatId).lastOrNull { it.direction == "out" && it.text.isNotBlank() }
        if (lastOut == null) { toast("No sent text to speak. Send a reply first."); return }
        bg.execute {
            val r = runCatching {
                val f = File(crm.mediaDir(), "voice_${System.currentTimeMillis()}.mp3")
                ai.speechToFile(lastOut.text, f, crm.setting(CrmStore.S_TTS_VOICE, "alloy"), crm.setting(CrmStore.S_TTS_MODEL, "gpt-4o-mini-tts"))
                client.sendVoice(openChatId, f)
            }
            mainHandler.post { toast(if (r.isSuccess) "Voice sent" else "Voice failed: ${r.exceptionOrNull()?.message}") }
        }
    }

    private fun emojiPicker() {
        val emojis = arrayOf("😀","😂","🥰","😎","🔥","👍","🙏","🎉","💯","❤️","✅","⭐","🚀","💡","📁","☁️")
        AlertDialog.Builder(this).setTitle("Insert emoji into reply")
            .setItems(emojis) { _, idx ->
                val e = emojis[idx]
                // Quick-send into open chat, or store as signature emoji.
                if (openChatId != 0L) {
                    val client = tgClient()
                    if (client != null) bg.execute { runCatching { client.sendMessage(openChatId, e) }; mainHandler.post { showConversation(openChatId) } }
                } else toast("Emoji: $e")
            }
            .setPositiveButton("Set premium custom emoji ID") { _, _ -> customEmojiDialog() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun customEmojiDialog() {
        val input = EditText(this).apply { hint = "custom_emoji_id (from Telegram premium sticker pack)"; setText(crm.setting(CrmStore.S_CUSTOM_EMOJI_ID, "")) }
        AlertDialog.Builder(this).setTitle("Premium custom emoji")
            .setMessage("Paste a custom_emoji_id to prepend to AI replies. Leave empty for normal emoji. Animated premium emoji may not render for bots — Telegram decides.")
            .setView(input).setPositiveButton("Save") { _, _ -> crm.setSetting(CrmStore.S_CUSTOM_EMOJI_ID, input.text.toString().trim()); toast("Saved") }
            .setNegativeButton("Cancel", null).show()
    }

    // ================= Inbox Automation (2.3.0) =================
    private fun toggleInboxAutomation() {
        val cur = crm.settingBool(CrmStore.S_INBOX_AUTO, false)
        crm.setSettingBool(CrmStore.S_INBOX_AUTO, !cur)
        if (!cur) {
            InboxAutomationWorker.schedule(this)
            toast("Inbox automation ON — background worker every ~15 min (needs network + battery not low)")
        } else {
            InboxAutomationWorker.cancel(this)
            toast("Inbox automation OFF")
        }
        panel.text = InboxAutomationEngine(this).automationStatusText()
    }

    private fun runInboxAutomationNow() {
        val client = tgClient() ?: return
        panel.text = "Running inbox automation… (sync, AI reply, lead scoring, follow-ups, queue)"
        bg.execute {
            val result = runCatching {
                val ai = AiAgentEngine.aiClient(this@MainActivity)
                val engine = InboxAutomationEngine(this@MainActivity)
                val r = engine.processUpdates(client, ai, autoReply = true)
                val followUps = engine.runFollowUps(client, ai)
                val queued = engine.processOutboundQueue(client)
                "New messages: ${r.newMessages}\nAuto-replies: ${r.autoReplied}\nWelcome sent: ${r.welcomed}\n" +
                    "Leads updated: ${r.leadsUpdated}\nFollow-ups sent: $followUps\nQueue sent: $queued\n\n" +
                    engine.automationStatusText()
            }
            mainHandler.post {
                panel.text = result.getOrElse { "Automation failed: ${it.message}\n\nCheck bot token / AI key / network." }
            }
        }
    }

    private fun showAutomationStatus() {
        val engine = InboxAutomationEngine(this)
        val queue = crm.queueTasks().takeLast(15)
        val queueText = if (queue.isEmpty()) "Queue is empty." else queue.joinToString("\n") {
            "• [${it.status}] chat ${it.chatId} (${it.kind}) attempts=${it.attempts} ${it.text.take(50)}${if (it.lastError.isNotBlank()) " — ${it.lastError}" else ""}"
        }
        panel.text = engine.automationStatusText() + "\n\nOutbound queue (latest):\n" + queueText
    }

    private fun automationSettingsDialog() {
        val view = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 24, 48, 8) }
        fun field(hint: String, value: String): EditText = EditText(this).apply { this.hint = hint; setText(value) }
        val welcomeF = field("Auto welcome on /start (ON/OFF)", if (crm.settingBool(CrmStore.S_AUTO_WELCOME, false)) "ON" else "OFF")
        val scoringF = field("AI lead scoring (ON/OFF)", if (crm.settingBool(CrmStore.S_LEAD_SCORING, false)) "ON" else "OFF")
        val followF = field("Auto follow-ups (ON/OFF)", if (crm.settingBool(CrmStore.S_FOLLOW_UP, false)) "ON" else "OFF")
        val hoursF = field("Follow-up interval in hours (1-720)", crm.setting(CrmStore.S_FOLLOW_UP_HOURS, "24"))
        val queueF = field("Outbound queue processing (ON/OFF)", if (crm.settingBool(CrmStore.S_OUTBOUND_QUEUE, true)) "ON" else "OFF")
        val quietStartF = field("Quiet hours start (0-23)", crm.setting(CrmStore.S_QUIET_START, "23"))
        val quietEndF = field("Quiet hours end (0-23)", crm.setting(CrmStore.S_QUIET_END, "7"))
        listOf(welcomeF, scoringF, followF, hoursF, queueF, quietStartF, quietEndF).forEach { view.addView(it) }
        fun onOff(s: String, def: Boolean): Boolean = when (s.trim().uppercase()) {
            "ON", "TRUE", "YES", "1" -> true; "OFF", "FALSE", "NO", "0" -> false; else -> def
        }
        AlertDialog.Builder(this).setTitle("Inbox automation settings")
            .setMessage("Auto-reply itself is controlled by the AI auto-reply toggle. Quiet hours pause welcome/reply/follow-up/queue sends (inbox is still stored). Follow-ups: max 3 per lead, only for engaged private chats.")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                crm.setSettingBool(CrmStore.S_AUTO_WELCOME, onOff(welcomeF.text.toString(), false))
                crm.setSettingBool(CrmStore.S_LEAD_SCORING, onOff(scoringF.text.toString(), false))
                crm.setSettingBool(CrmStore.S_FOLLOW_UP, onOff(followF.text.toString(), false))
                crm.setSetting(CrmStore.S_FOLLOW_UP_HOURS, hoursF.text.toString().trim().ifBlank { "24" })
                crm.setSettingBool(CrmStore.S_OUTBOUND_QUEUE, onOff(queueF.text.toString(), true))
                crm.setSetting(CrmStore.S_QUIET_START, quietStartF.text.toString().trim().ifBlank { "23" })
                crm.setSetting(CrmStore.S_QUIET_END, quietEndF.text.toString().trim().ifBlank { "7" })
                toast("Automation settings saved")
                panel.text = InboxAutomationEngine(this).automationStatusText()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun queueBroadcastDialog() {
        val input = EditText(this).apply { hint = "Broadcast message to all private contacts…" }
        AlertDialog.Builder(this).setTitle("Queue broadcast")
            .setMessage("The message is queued first, then sent by 'Run inbox automation now' or the background worker (with retries). Only users who messaged your bot can receive it.")
            .setView(input)
            .setPositiveButton("Queue") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isBlank()) { toast("Message is empty"); return@setPositiveButton }
                val targets = crm.contacts().filter { it.chatType == "private" }.map { it.chatId }
                if (targets.isEmpty()) { toast("No private contacts yet — sync inbox first"); return@setPositiveButton }
                val queued = AiAgentEngine(this).queueBroadcast(targets, text)
                toast("Queued $queued message(s). Tap 'Automation status' to track, or run automation now.")
                panel.text = InboxAutomationEngine(this).automationStatusText()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun aiSettingsDialog() {
        val view = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 24, 48, 8) }
        fun field(hint: String, value: String): EditText = EditText(this).apply { this.hint = hint; setText(value) }
        val keyF = field("AI API key (encrypted on device)", if (secure.has(SecureStore.KEY_AI_API_KEY)) "•••••••• (saved — type to replace)" else "")
        val baseF = field("Base URL", crm.setting(CrmStore.S_AI_BASE_URL, "https://api.openai.com/v1"))
        val modelF = field("Model", crm.setting(CrmStore.S_AI_MODEL, "gpt-4o-mini"))
        val personaF = field("Agent persona / instructions", crm.setting(CrmStore.S_AI_PERSONA, ""))
        val sttF = field("STT model (voice notes)", crm.setting(CrmStore.S_STT_MODEL, "whisper-1"))
        val ttsF = field("TTS model", crm.setting(CrmStore.S_TTS_MODEL, "gpt-4o-mini-tts"))
        val voiceF = field("TTS voice", crm.setting(CrmStore.S_TTS_VOICE, "alloy"))
        listOf(keyF, baseF, modelF, personaF, sttF, ttsF, voiceF).forEach { view.addView(it) }
        AlertDialog.Builder(this).setTitle("AI Agent settings (bring your own key)")
            .setMessage("Works with OpenAI, OpenRouter, Groq or any OpenAI-compatible API. Your key is encrypted with Android Keystore and never bundled in the app. Voice calls are NOT supported by the Bot API — voice notes (STT/TTS) are.")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val k = keyF.text.toString().trim()
                if (k.isNotBlank() && !k.startsWith("••••")) secure.put(SecureStore.KEY_AI_API_KEY, k)
                crm.setSetting(CrmStore.S_AI_BASE_URL, baseF.text.toString().trim().ifBlank { "https://api.openai.com/v1" })
                crm.setSetting(CrmStore.S_AI_MODEL, modelF.text.toString().trim().ifBlank { "gpt-4o-mini" })
                crm.setSetting(CrmStore.S_AI_PERSONA, personaF.text.toString().trim())
                crm.setSetting(CrmStore.S_STT_MODEL, sttF.text.toString().trim().ifBlank { "whisper-1" })
                crm.setSetting(CrmStore.S_TTS_MODEL, ttsF.text.toString().trim().ifBlank { "gpt-4o-mini-tts" })
                crm.setSetting(CrmStore.S_TTS_VOICE, voiceF.text.toString().trim().ifBlank { "alloy" })
                toast("AI settings saved")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun telegramAccountLoginDialog() {
        val view = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 24, 48, 8) }
        fun field(hint: String, value: String): EditText = EditText(this).apply { this.hint = hint; setText(value) }
        val idF = field("api_id (my.telegram.org/apps)", crm.setting(CrmStore.S_TG_API_ID, ""))
        val phoneF = field("Phone number +880…", crm.setting(CrmStore.S_TG_ACCOUNT_PHONE, ""))
        view.addView(idF); view.addView(phoneF)
        AlertDialog.Builder(this).setTitle("Telegram personal account login (TDLib)")
            .setMessage("Personal-account login (your own Saved Messages) needs the native TDLib library + your api_id/api_hash. This build stores your api_id/phone ONLY (api_hash is never collected here) and prepares the flow. Full TDLib login ships in the next build step after you confirm your api_id. Never share OTP or api_hash in chat.\n\nBot API above works right now without any of this.")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                crm.setSetting(CrmStore.S_TG_API_ID, idF.text.toString().trim())
                crm.setSetting(CrmStore.S_TG_ACCOUNT_PHONE, phoneF.text.toString().trim())
                toast("Saved. TDLib login is the next step — see README.")
                log.add("Telegram account (TDLib) settings saved (api_hash not collected)")
            }.setNegativeButton("Cancel", null).show()
    }


    // ================= Health, Permissions, Auto Backup (2.1.0) =================
    private fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else true

    private fun hasMediaPermissions(): Boolean {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            needed += Manifest.permission.READ_MEDIA_IMAGES
            needed += Manifest.permission.READ_MEDIA_VIDEO
            needed += Manifest.permission.READ_MEDIA_AUDIO
        } else {
            needed += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return needed.all { checkSelfPermission(it) == PM.PERMISSION_GRANTED }
    }

    private fun requestAllFilesAccess() {
        if (hasAllFilesAccess()) { toast("All Files Access already granted"); showHealthAndPermissions(); return }
        runCatching {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
            toast("Turn ON 'Allow access to manage all files', then come back")
        }.onFailure { toast("Open Settings > Apps > CloudNest > All files access") }
    }

    private fun requestMediaPermissions() {
        val needed = if (Build.VERSION.SDK_INT >= 33) arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO
        ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        requestPermissions(needed, REQUEST_MEDIA)
        toast("Allow Photos/Videos/Audio so CloudNest can scan your library automatically")
    }

    private fun requestUnrestrictedBattery() {
        runCatching {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } else toast("Battery already unrestricted")
        }.onFailure { openAppSettings() }
    }

    private fun openAppSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }

    private fun showHealthAndPermissions() {
        val manifest = crm.manifest()
        val uploaded = manifest.size
        val removed = manifest.count { it.deletedLocal }
        val autoOn = crm.settingBool(CrmStore.S_AUTO_BACKUP, false)
        val delOn = crm.settingBool(CrmStore.S_DELETE_AFTER_UPLOAD, false) || crm.settingBool(CrmStore.S_AUTO_DELETE, false)
        val connected = secure.has(SecureStore.KEY_BOT_TOKEN)
        val text = buildString {
            append("Health and permissions\n")
            append("Everything CloudNest needs to back up automatically.\n\n")
            append("${if (hasAllFilesAccess()) "✅" else "ℹ️"} All Files Access: ${if (hasAllFilesAccess()) "Granted" else "Not granted — tap 'All Files Access' below"}\n")
            append("${if (hasMediaPermissions()) "✅" else "ℹ️"} Photos / Videos / Audio permission: ${if (hasMediaPermissions()) "Granted" else "Not granted — tap 'Allow Photos/Videos'"}\n")
            append("${if (connected) "✅" else "❗"} Telegram connection: ${if (connected) "Bot token saved (cloud chat ${if (cloudChatId!=0L) cloudChatId else "not chosen yet"})" else "Not connected — use Connect Telegram bot"}\n")
            append("${if (autoOn) "✅" else "ℹ️"} Automatic backup: ${if (autoOn) "ON (checks every ~15 min when online)" else "OFF — turn ON below, then permissions do the rest"}\n")
            append("${if (delOn) "✅" else "ℹ️"} Delete after backup: ${if (delOn) "ON (only after Telegram verification)" else "OFF — files stay on the phone"}\n")
            append("ℹ️ Unrestricted battery: set CloudNest to 'Unrestricted' in Battery settings so background backup is not killed (tap Battery button).\n")
            append("ℹ️ On Xiaomi/Oppo/Vivo/Realme/Huawei/Samsung also allow Autostart and lock CloudNest in Recents.\n\n")
            append("In Telegram: $uploaded file(s) uploaded from this phone, $removed removed from phone.\n")
            append("Tap 'Scan device' to count waiting files. With All Files Access OFF the scan may show 0 on some phones — that is Android blocking it, not the backup failing.")
        }
        panel.text = text
        log.add("Health screen shown: allFiles=${hasAllFilesAccess()} media=${hasMediaPermissions()} auto=$autoOn")
    }

    private fun scanDeviceFiles() {
        if (!hasMediaPermissions() && !hasAllFilesAccess()) {
            toast("Grant Photos/Videos permission or All Files Access first")
            requestMediaPermissions(); return
        }
        panel.text = "Scanning device library (photos, videos, audio, documents)…"
        bg.execute {
            val r = runCatching {
                val scanner = DeviceScanner(this@MainActivity)
                val found = scanner.scan()
                val pending = scanner.pending(found, crm.manifest(), prefs.approved())
                val byCat = pending.groupBy { it.category }.mapValues { it.value.size }
                "Device scan done\nFound on device: ${found.size} file(s)\nWaiting to upload: ${pending.size}\nBy category: ${byCat.entries.joinToString(", ") { "${it.key}=${it.value}" }}\n\nNext: tap 'Backup ALL waiting files now' or turn ON Automatic backup."
            }
            mainHandler.post { panel.text = r.getOrElse { "Scan failed: ${it.message}" } }
        }
    }

    private fun backupAllPending() {
        val client = tgClient() ?: return
        if (cloudChatId == 0L) { toast("Choose a cloud chat first"); pickCloudChat(); return }
        if (!hasMediaPermissions() && !hasAllFilesAccess()) { toast("Grant permission first so files can be read"); requestMediaPermissions(); return }
        val dialog = ProgressDialog(this).apply { setTitle("Backing up all waiting files to Telegram…"); setProgressStyle(ProgressDialog.STYLE_HORIZONTAL); setCancelable(false); show() }
        bg.execute {
            val scanner = DeviceScanner(this@MainActivity)
            val pending = scanner.pending(scanner.scan(), crm.manifest(), prefs.approved())
            val engine = CloudBackupEngine(this@MainActivity)
            var ok = 0; var fail = 0
            dialog.max = pending.size.coerceAtLeast(1)
            pending.forEachIndexed { idx, f ->
                mainHandler.post { dialog.progress = idx + 1; dialog.setMessage("Uploading ${f.name} (${idx + 1}/${pending.size})") }
                try {
                    val entry = engine.uploadOne(client, cloudChatId, f.uri, f.name, f.category)
                    ok++
                    if (crm.settingBool(CrmStore.S_DELETE_AFTER_UPLOAD, false)) {
                        if (engine.deleteOriginal(f.uri)) {
                            val list = crm.manifest(); list.firstOrNull { it.id == entry.id }?.deletedLocal = true; crm.saveManifest(list)
                        }
                    }
                } catch (e: Exception) { fail++; log.add("Auto backup-all failed ${f.name}: ${e.message}") }
            }
            mainHandler.post {
                dialog.dismiss()
                toast("Backup done: $ok uploaded, $fail failed")
                panel.text = "Backup ALL finished\nUploaded: $ok\nFailed: $fail\n\n" + engine.manifestText()
            }
        }
    }

    private fun toggleAutoBackup() {
        val cur = crm.settingBool(CrmStore.S_AUTO_BACKUP, false)
        AlertDialog.Builder(this).setTitle("Automatic backup")
            .setMessage("Currently ${if (cur) "ON" else "OFF"}.\n\nWhen ON: after you grant Photos/Videos (or All Files) permission and connect Telegram, CloudNest automatically scans and uploads new files in the background (WorkManager, about every 15 minutes when online). No need to pick files by hand.\n\nImportant: also set Battery to Unrestricted, otherwise the phone may kill background work.")
            .setPositiveButton("Turn ${if (cur) "OFF" else "ON"}") { _, _ ->
                val next = !cur
                crm.setSettingBool(CrmStore.S_AUTO_BACKUP, next)
                if (next) {
                    AutoBackupWorker.schedule(this)
                    if (!hasMediaPermissions() && !hasAllFilesAccess()) requestMediaPermissions()
                    toast("Automatic backup ON — grant permissions, then it runs by itself")
                } else {
                    AutoBackupWorker.cancel(this)
                    toast("Automatic backup OFF")
                }
                log.add("Automatic backup ${if (next) "ON" else "OFF"}")
                showHealthAndPermissions()
            }.setNegativeButton("Cancel", null).show()
    }


    // ================= TDLib personal account -> Saved Messages (2.2.0) =================
    private fun tdlibClientOrNull(): TdlibClient? {
        tdlibClient?.let { return it }
        val apiId = crm.setting(CrmStore.S_TG_API_ID, "").toIntOrNull()
        val apiHash = secure.get(SecureStore.KEY_TDLIB_API_HASH)
        if (apiId == null || apiHash.isBlank()) { toast("TDLib: set api_id/api_hash first (personal account setup)"); return null }
        if (!TdlibNative.ensureLoaded()) {
            toast("TDLib native library (libtdjson.so) not in this build yet — Bot API still works. See README 'TDLib setup'.")
            log.add("TDLib unavailable: ${TdlibNative.error}")
            return null
        }
        val client = TdlibClient(this, apiId, apiHash,
            File(filesDir, "tdlib/db"), File(filesDir, "tdlib/files")) { update ->
            val st = TdlibAuthFlow.stateOf(update)
            mainHandler.post {
                when (st) {
                    TdlibAuthFlow.WAIT_CODE -> toast("Telegram code sent — tap 'Enter Telegram code'")
                    TdlibAuthFlow.WAIT_PASSWORD -> toast("Two-step password needed — tap 'Enter Telegram code' and type password")
                    TdlibAuthFlow.READY -> { toast("TDLib logged in"); refreshTdlibSavedChat() }
                }
            }
        }
        tdlibClient = client
        return client
    }

    private fun refreshTdlibSavedChat() {
        val client = tdlibClient ?: return
        bg.execute {
            runCatching {
                val me = client.getMe()
                val chatId = client.getSavedMessagesChatId()
                tdlibSavedChatId = chatId
                crm.setSettingLong(CrmStore.S_TDLIB_SAVED_CHAT_ID, chatId)
                crm.setSettingLong(CrmStore.S_TDLIB_USER_ID, me.optLong("id"))
                crm.setSetting(CrmStore.S_TDLIB_USERNAME, me.optString("username"))
                mainHandler.post { toast("Saved Messages ready (chat $chatId)"); showHealthAndPermissions() }
            }.onFailure { mainHandler.post { toast("TDLib ready check failed: ${it.message}") } }
        }
    }

    private fun tdlibLoginDialog() {
        val view = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 24, 48, 8) }
        fun field(hint: String, value: String): EditText = EditText(this).apply { this.hint = hint; setText(value) }
        val idF = field("api_id (my.telegram.org/apps)", crm.setting(CrmStore.S_TG_API_ID, ""))
        val hashF = field("api_hash (encrypted on device)", if (secure.has(SecureStore.KEY_TDLIB_API_HASH)) "•••••••• (saved)" else "")
        val phoneF = field("Phone +880…", crm.setting(CrmStore.S_TDLIB_PHONE, crm.setting(CrmStore.S_TG_ACCOUNT_PHONE, "")))
        view.addView(idF); view.addView(hashF); view.addView(phoneF)
        AlertDialog.Builder(this).setTitle("Telegram personal account (TDLib)")
            .setMessage("This logs in YOUR Telegram account so files go to your own Saved Messages.\n\n1) Get api_id + api_hash at my.telegram.org/apps\n2) Enter phone, tap Login\n3) Enter the code Telegram sends you (in Telegram app / SMS)\n4) If you have 2-step verification, enter that password too.\n\napi_hash is encrypted on this device. OTP/password are never stored or logged. Never share them in chat.\n\nNote: this needs libtdjson.so in the APK — if it is missing you will see a clear message and Bot API keeps working.")
            .setView(view)
            .setPositiveButton("Login") { _, _ ->
                val apiId = idF.text.toString().trim()
                val hash = hashF.text.toString().trim()
                val phone = phoneF.text.toString().trim()
                if (apiId.isBlank() || phone.isBlank()) { toast("api_id and phone are required"); return@setPositiveButton }
                crm.setSetting(CrmStore.S_TG_API_ID, apiId)
                crm.setSetting(CrmStore.S_TDLIB_PHONE, phone)
                if (hash.isNotBlank() && !hash.startsWith("••••")) secure.put(SecureStore.KEY_TDLIB_API_HASH, hash)
                bg.execute {
                    val r = runCatching {
                        val client = tdlibClientOrNull() ?: error("TDLib not available in this build")
                        client.setPhoneNumber(phone)
                        true
                    }
                    mainHandler.post {
                        r.onSuccess { toast("Code sent to Telegram — tap 'Enter Telegram code'") }
                         .onFailure { toast("TDLib login failed: ${it.message}") }
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun tdlibCodeDialog() {
        val client = tdlibClientOrNull() ?: return
        val input = EditText(this).apply { hint = "Telegram code OR 2-step password" }
        AlertDialog.Builder(this).setTitle("Enter Telegram code / password")
            .setMessage("Type the code Telegram sent you. If 2-step verification is on and it asks for a password, type your 2-step password instead. Nothing is stored.")
            .setView(input)
            .setPositiveButton("Submit") { _, _ ->
                val v = input.text.toString().trim(); if (v.isBlank()) return@setPositiveButton
                bg.execute {
                    val r = runCatching {
                        try { client.checkAuthenticationCode(v) }
                        catch (e: Exception) { client.checkAuthenticationPassword(v) }
                    }
                    mainHandler.post {
                        r.onSuccess { toast("Accepted — checking Saved Messages…"); refreshTdlibSavedChat() }
                         .onFailure { toast("Code/password rejected: ${it.message}") }
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun tdlibStatus() {
        val native = TdlibNative.ensureLoaded()
        val saved = crm.settingLong(CrmStore.S_TDLIB_SAVED_CHAT_ID, 0L)
        panel.text = "TDLib (personal account) status\n" +
            "Native libtdjson.so: ${if (native) "loaded" else "NOT in build (${TdlibNative.error.ifBlank { "missing" }})"}\n" +
            "api_id saved: ${crm.setting(CrmStore.S_TG_API_ID, "").isNotBlank()}\n" +
            "api_hash saved (encrypted): ${secure.has(SecureStore.KEY_TDLIB_API_HASH)}\n" +
            "Logged-in user: @${crm.setting(CrmStore.S_TDLIB_USERNAME, "")} (id ${crm.settingLong(CrmStore.S_TDLIB_USER_ID, 0L)})\n" +
            "Saved Messages chat: ${if (saved != 0L) saved else "not resolved yet — login first"}\n\n" +
            "Bot API cloud (previous section) works without any of this."
    }

    private fun tdlibUploadSelected() {
        if (selected.isEmpty()) { toast("Select files first"); return }
        val client = tdlibClientOrNull() ?: return
        var saved = crm.settingLong(CrmStore.S_TDLIB_SAVED_CHAT_ID, tdlibSavedChatId)
        val dialog = ProgressDialog(this).apply { setTitle("Uploading to Saved Messages (TDLib)…"); setProgressStyle(ProgressDialog.STYLE_HORIZONTAL); setCancelable(false); show() }
        val snapshot = selected.toList()
        bg.execute {
            val r = runCatching {
                if (saved == 0L) { saved = client.getSavedMessagesChatId(); crm.setSettingLong(CrmStore.S_TDLIB_SAVED_CHAT_ID, saved) }
                val engine = TdlibSavedMessagesEngine(this@MainActivity)
                var ok = 0; var fail = 0
                dialog.max = snapshot.size.coerceAtLeast(1)
                snapshot.forEachIndexed { idx, uri ->
                    mainHandler.post { dialog.progress = idx + 1; dialog.setMessage("Uploading ${name(uri)}") }
                    try {
                        val entry = engine.uploadOne(client, saved, uri, name(uri), categoryOf(uri))
                        ok++
                        if (crm.settingBool(CrmStore.S_DELETE_AFTER_UPLOAD, false) && engineDeleteOriginal(uri)) {
                            val list = crm.manifest(); list.firstOrNull { it.id == entry.id }?.deletedLocal = true; crm.saveManifest(list)
                        }
                    } catch (e: Exception) { fail++; log.add("TDLib upload failed ${name(uri)}: ${e.message}") }
                }
                ok to fail
            }
            mainHandler.post {
                dialog.dismiss()
                r.onSuccess { (ok, fail) -> toast("Saved Messages: $ok uploaded, $fail failed"); panel.text = engineText() }
                 .onFailure { toast("TDLib upload failed: ${it.message}"); panel.text = "TDLib upload failed: ${it.message}" }
            }
        }
    }

    private fun engineText(): String = CloudBackupEngine(this).manifestText()
    private fun engineDeleteOriginal(uri: Uri): Boolean = CloudBackupEngine(this).deleteOriginal(uri)

    companion object {
        const val PICK = 101
        const val SAVE_RESTORE = 102
        const val REQUEST_NOTIFICATIONS = 44
        const val REQUEST_MEDIA = 45
    }
}
