package com.fitbridge.opengymhealth.androiddata

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.fitbridge.opengymhealth.data.ExerciseCatalog
import com.fitbridge.opengymhealth.data.OpenGymParser
import com.fitbridge.opengymhealth.model.OpenGymDataset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

class OpenGymStorageRepository(
    private val context: Context,
    private val catalog: ExerciseCatalog
) {

    private data class DocEntry(
        val uri: Uri,
        val name: String,
        val lastModified: Long
    )

    private val cacheFile = File(context.filesDir, "last_opengym_cache.json")

    fun persistTreePermission(treeUri: Uri): String {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        return extractFolderLabel(treeUri)
    }

    fun persistFilePermission(fileUri: Uri): String {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(fileUri, flags)
        }
        return queryDisplayName(fileUri)
    }

    suspend fun loadFromFolder(treeUriString: String): Result<OpenGymDataset> = withContext(Dispatchers.IO) {
        runCatching {
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val candidates = ArrayList<DocEntry>()

            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                    val lower = name.lowercase()
                    if (lower.endsWith(".json") || lower.endsWith(".zip") || lower.endsWith(".csv")) {
                        val childId = cursor.getString(idIdx)
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                        candidates.add(DocEntry(childUri, name, mod))
                    }
                }
            }

            if (candidates.isEmpty()) {
                throw IllegalStateException("所选文件夹中未找到 openGym 备份文件 (.json / .zip / .csv)")
            }

            // Prefer opengym-backup-*.json sorted by newest date / modified timestamp
            val best = candidates.sortedWith(
                compareByDescending<DocEntry> { it.name.startsWith("opengym-backup", ignoreCase = true) }
                    .thenByDescending { it.lastModified }
                    .thenByDescending { it.name }
            ).first()

            val dataset = readAndCacheUri(best.uri, best.name)
            dataset
        }
    }

    suspend fun loadFromFile(fileUri: Uri): Result<OpenGymDataset> = withContext(Dispatchers.IO) {
        runCatching {
            val name = queryDisplayName(fileUri)
            readAndCacheUri(fileUri, name)
        }
    }

    suspend fun loadCachedDataset(): OpenGymDataset? = withContext(Dispatchers.IO) {
        if (!cacheFile.exists()) return@withContext null
        runCatching {
            val text = cacheFile.readText(StandardCharsets.UTF_8)
            OpenGymParser.parseJson(text, catalog, "本地缓存的 openGym 备份")
        }.getOrNull()
    }

    private fun readAndCacheUri(uri: Uri, name: String): OpenGymDataset {
        val lower = name.lowercase()
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取文件：$name")
        return input.use { stream ->
            if (lower.endsWith(".json")) {
                val raw = stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                runCatching { cacheFile.writeText(raw, StandardCharsets.UTF_8) }
                OpenGymParser.parseJson(raw, catalog, name)
            } else {
                OpenGymParser.parseAuto(name, stream, catalog)
            }
        }
    }

    fun queryDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "opengym-backup"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "opengym-backup"
    }

    private fun extractFolderLabel(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        return docId?.substringAfter(':')?.ifBlank { docId } ?: treeUri.lastPathSegment ?: "已选择文件夹"
    }
}
