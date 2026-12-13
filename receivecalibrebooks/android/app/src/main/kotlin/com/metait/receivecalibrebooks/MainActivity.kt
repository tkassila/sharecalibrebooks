package com.metait.receivecalibrebooks

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Executors

/**
 * Provides Android storage bridging for both:
 * 1) Direct /Books folder permissions (Android <= 10 WRITE_EXTERNAL_STORAGE and Android 11+ MANAGE_EXTERNAL_STORAGE)
 * 2) Android Storage Access Framework (SAF) folder picking and verified file commits.
 */
class MainActivity : FlutterActivity() {

    companion object {
        private const val CHANNEL = "com.metait.receivecalibrebooks/storage"
        private const val REQ_PICK_SAF = 4101
        private const val REQ_MANAGE_STORAGE = 4102
        private const val REQ_LEGACY_STORAGE = 4103
    }

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var pendingSafResult: MethodChannel.Result? = null
    private var pendingDirectPermissionResult: MethodChannel.Result? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "hasDirectStoragePermission" -> result.success(hasDirectStoragePermission())
                    "requestDirectStoragePermission" -> requestDirectStoragePermission(result)
                    "hasSafPermission" -> result.success(hasSafPermission(call.argument<String>("treeUri")))
                    "pickSafDirectory" -> openSafDirectoryPicker(result)
                    "listSafFileNames" -> listSafFileNames(call.argument<String>("treeUri"), result)
                    "writeFileToSaf" -> writeFileToSaf(call, result)
                    "getDeviceInfo" -> result.success(getDeviceInfo())
                    else -> result.notImplemented()
                }
            }
    }

    private fun getDeviceInfo(): Map<String, String> {
        val manufacturer = (Build.MANUFACTURER ?: "").trim()
        val model = (Build.MODEL ?: "").trim()
        val combinedModel = when {
            manufacturer.isEmpty() -> model
            model.isEmpty() -> manufacturer
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
        }.ifEmpty { "Android" }

        val androidVersion = (Build.VERSION.RELEASE ?: "").trim()
        val fullModel = if (androidVersion.isNotEmpty()) {
            "$combinedModel (Android $androidVersion)"
        } else {
            combinedModel
        }

        val globalName = try {
            Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)?.trim()
        } catch (_: Exception) {
            null
        }
        val friendlyName = if (!globalName.isNullOrBlank()) globalName else combinedModel

        return mapOf(
            "deviceName" to friendlyName,
            "deviceModel" to fullModel
        )
    }

    private fun hasDirectStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestDirectStoragePermission(result: MethodChannel.Result) {
        if (hasDirectStoragePermission()) {
            result.success(true)
            return
        }
        if (pendingDirectPermissionResult != null) {
            result.error("BUSY", "Permission request already in progress", null)
            return
        }
        pendingDirectPermissionResult = result

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivityForResult(intent, REQ_MANAGE_STORAGE)
            } catch (_: Exception) {
                val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                startActivityForResult(fallback, REQ_MANAGE_STORAGE)
            }
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                REQ_LEGACY_STORAGE
            )
        }
    }

    private fun hasSafPermission(treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        val target = Uri.parse(treeUriString)
        return contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == target && perm.isWritePermission
        }
    }

    private fun openSafDirectoryPicker(result: MethodChannel.Result) {
        if (pendingSafResult != null) {
            result.error("BUSY", "SAF picker already open", null)
            return
        }
        pendingSafResult = result
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        startActivityForResult(intent, REQ_PICK_SAF)
    }

    private fun listSafFileNames(treeUriString: String?, result: MethodChannel.Result) {
        if (treeUriString.isNullOrBlank()) {
            result.success(emptyList<String>())
            return
        }
        ioExecutor.execute {
            try {
                val treeUri = Uri.parse(treeUriString)
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val names = mutableListOf<String>()
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol) else null
                        if (!name.isNullOrBlank()) {
                            names.add(name)
                        }
                    }
                }
                runOnUiThread { result.success(names) }
            } catch (e: Exception) {
                runOnUiThread { result.error("SAF_LIST_ERROR", e.message, null) }
            }
        }
    }

    private fun writeFileToSaf(call: MethodCall, result: MethodChannel.Result) {
        val treeUriString = call.argument<String>("treeUri")
        val sourcePath = call.argument<String>("sourcePath")
        val fileName = call.argument<String>("fileName")
        val mimeType = call.argument<String>("mimeType") ?: "application/octet-stream"

        if (treeUriString.isNullOrBlank() || sourcePath.isNullOrBlank() || fileName.isNullOrBlank()) {
            result.error("INVALID_ARGS", "treeUri, sourcePath and fileName are required", null)
            return
        }

        ioExecutor.execute {
            try {
                val treeUri = Uri.parse(treeUriString)
                val treeDoc = DocumentFile.fromTreeUri(this, treeUri)
                    ?: throw IllegalStateException("Unable to access SAF directory: $treeUriString")

                // Replace existing book with the same name so updates overwrite cleanly without duplicates
                treeDoc.findFile(fileName)?.delete()

                val targetDoc = treeDoc.createFile(mimeType, fileName)
                    ?: throw IllegalStateException("Failed to create file in SAF directory: $fileName")

                val sourceFile = File(sourcePath)
                FileInputStream(sourceFile).use { input ->
                    contentResolver.openOutputStream(targetDoc.uri, "wt").use { output ->
                        if (output == null) {
                            throw IllegalStateException("Failed to open SAF output stream for $fileName")
                        }
                        input.copyTo(output, bufferSize = 64 * 1024)
                        output.flush()
                    }
                }
                runOnUiThread { result.success(null) }
            } catch (e: Exception) {
                runOnUiThread { result.error("SAF_WRITE_ERROR", e.message, null) }
            }
        }
    }

    @Deprecated("Overrides FlutterActivity onActivityResult for SAF and All Files Access callbacks")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_PICK_SAF -> {
                val callback = pendingSafResult
                pendingSafResult = null
                if (resultCode != Activity.RESULT_OK || data?.data == null) {
                    callback?.success(null)
                    return
                }
                val uri = data.data!!
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    contentResolver.takePersistableUriPermission(uri, flags)
                } catch (_: SecurityException) {
                }
                val doc = DocumentFile.fromTreeUri(this, uri)
                val displayName = doc?.name ?: uri.lastPathSegment ?: uri.toString()
                callback?.success(mapOf("treeUri" to uri.toString(), "displayName" to displayName))
            }

            REQ_MANAGE_STORAGE -> {
                val callback = pendingDirectPermissionResult
                pendingDirectPermissionResult = null
                callback?.success(hasDirectStoragePermission())
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LEGACY_STORAGE) {
            val callback = pendingDirectPermissionResult
            pendingDirectPermissionResult = null
            callback?.success(hasDirectStoragePermission())
        }
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
