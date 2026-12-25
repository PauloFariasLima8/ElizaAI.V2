package com.example.files

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

private const val TAG = "DeviceFileManager"
private const val MAX_TEXT_CHARS = 60_000
private const val MAX_INLINE_BYTES = 18 * 1024 * 1024 // < 20 MB Firebase AI Logic limit
private const val MAX_IMAGE_DIMENSION = 1024

sealed interface FilePayload {
    data class TextContent(val text: String) : FilePayload
    data class ImageBitmap(val bitmap: Bitmap) : FilePayload
    data class VideoDocument(
        val bytes: ByteArray,
        val mimeType: String,
        val previewFrame: Bitmap?,
        val durationLabel: String
    ) : FilePayload
    data class BinaryDocument(val bytes: ByteArray, val mimeType: String) : FilePayload
}

data class AttachedDeviceFile(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val payload: FilePayload
) {
    val formattedSize: String
        get() = when {
            sizeBytes <= 0L -> ""
            sizeBytes < 1024L -> "$sizeBytes B"
            sizeBytes < 1024L * 1024L -> "${sizeBytes / 1024L} KB"
            else -> String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0))
        }
}

data class DeviceFolderEntry(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

data class CreatedDeviceFile(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val locationDescription: String,
    val sizeBytes: Long
)

data class ProjectSourceFile(
    val relativePath: String,
    val content: String,
    val sizeBytes: Long,
    val lineCount: Int
)

data class ProvisionFileSpec(
    val relativePath: String,
    val content: String
)

private val SKIPPED_PROJECT_DIRS = setOf(
    ".git", "node_modules", "build", ".gradle", "dist", ".next", ".nuxt",
    "target", "__pycache__", ".venv", "venv", "bin", "obj", ".idea", ".dart_tool"
)

class DeviceFileManager(private val context: Context) {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    fun tryTakePersistableReadPermission(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            Log.d(TAG, "Persistable permission not available for $uri (expected for Photo Picker)")
        }
    }

    fun tryTakePersistableReadWritePermission(uri: Uri): Boolean {
        return try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            true
        } catch (e: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                false
            } catch (e2: SecurityException) {
                Log.d(TAG, "Persistable RW permission not available for $uri")
                false
            }
        }
    }

    fun extractTreeDisplayName(treeUri: Uri): String {
        runCatching {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            resolver.query(
                rootUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (col >= 0 && !cursor.isNull(col)) {
                        val name = cursor.getString(col)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return Uri.decode(treeUri.lastPathSegment ?: "Projeto")
            .substringAfterLast(':')
            .substringAfterLast('/')
            .ifBlank { "Projeto Local" }
    }

    suspend fun readFile(uri: Uri): Result<AttachedDeviceFile> = withContext(Dispatchers.IO) {
        runCatching {
            val (name, reportedSize) = queryMetadata(uri)
            val mimeType = resolver.getType(uri) ?: guessMimeTypeFromName(name)

            if (reportedSize > MAX_INLINE_BYTES) {
                throw IllegalArgumentException(
                    "O arquivo \"$name\" excede o limite de 18 MB para leitura e análise."
                )
            }

            val payload: FilePayload = when {
                mimeType.startsWith("image/") -> {
                    val bitmap = decodeScaledBitmap(uri)
                        ?: throw IllegalStateException("Não foi possível decodificar a imagem \"$name\".")
                    FilePayload.ImageBitmap(bitmap)
                }

                mimeType.startsWith("video/") -> {
                    decodeVideoPayload(uri, mimeType)
                }

                isTextLikeMimeType(mimeType, name) -> {
                    val text = readUtf8Text(uri)
                    FilePayload.TextContent(text)
                }

                else -> {
                    val bytes = readBytesLimited(uri)
                    FilePayload.BinaryDocument(bytes, mimeType)
                }
            }

            val finalSize = if (reportedSize > 0L) {
                reportedSize
            } else {
                when (payload) {
                    is FilePayload.TextContent -> payload.text.toByteArray().size.toLong()
                    is FilePayload.VideoDocument -> payload.bytes.size.toLong()
                    is FilePayload.BinaryDocument -> payload.bytes.size.toLong()
                    is FilePayload.ImageBitmap -> 0L
                }
            }

            AttachedDeviceFile(
                uri = uri,
                displayName = name,
                mimeType = mimeType,
                sizeBytes = finalSize,
                payload = payload
            )
        }
    }

    suspend fun listFolderContents(treeUri: Uri): Result<List<DeviceFolderEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val entries = mutableListOf<DeviceFolderEntry>()
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )

                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext() && entries.size < 40) {
                        val childId = cursor.getString(idCol)
                        val childName = cursor.getString(nameCol) ?: "arquivo"
                        val childMime = cursor.getString(mimeCol) ?: "application/octet-stream"
                        val childSize = if (!cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        val isDir = childMime == DocumentsContract.Document.MIME_TYPE_DIR
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)

                        entries.add(
                            DeviceFolderEntry(
                                uri = childUri,
                                displayName = childName,
                                mimeType = childMime,
                                sizeBytes = childSize,
                                isDirectory = isDir
                            )
                        )
                    }
                }
                entries.sortedWith(compareBy<DeviceFolderEntry> { !it.isDirectory }.thenBy { it.displayName.lowercase() })
            }
        }

    suspend fun scanProjectTree(
        treeUri: Uri,
        maxFiles: Int = 55,
        maxTotalChars: Int = 180_000
    ): Result<List<ProjectSourceFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val collected = mutableListOf<ProjectSourceFile>()
            var remainingChars = maxTotalChars
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)

            fun walk(parentDocId: String, prefix: String, depth: Int) {
                if (depth > 5 || collected.size >= maxFiles || remainingChars <= 200) return
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )
                val subDirs = mutableListOf<Pair<String, String>>()
                val files = mutableListOf<Triple<String, String, Long>>()

                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        val childId = cursor.getString(idCol) ?: continue
                        val childName = cursor.getString(nameCol) ?: continue
                        val childMime = cursor.getString(mimeCol) ?: "application/octet-stream"
                        val childSize = if (!cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L

                        if (childMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (childName !in SKIPPED_PROJECT_DIRS) {
                                subDirs += childId to childName
                            }
                        } else if (childSize <= 180_000L && isTextLikeMimeType(childMime, childName)) {
                            files += Triple(childId, childName, childSize)
                        }
                    }
                }

                for ((fileId, fileName, fileSize) in files.sortedBy { it.second.lowercase() }) {
                    if (collected.size >= maxFiles || remainingChars <= 200) break
                    val relPath = if (prefix.isEmpty()) fileName else "$prefix/$fileName"
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, fileId)
                    val content = runCatching { readUtf8Text(docUri, minOf(24_000, remainingChars)) }.getOrNull() ?: continue
                    remainingChars -= content.length
                    collected += ProjectSourceFile(
                        relativePath = relPath,
                        content = content,
                        sizeBytes = if (fileSize > 0L) fileSize else content.toByteArray().size.toLong(),
                        lineCount = content.lines().size
                    )
                }

                for ((dirId, dirName) in subDirs.sortedBy { it.second.lowercase() }) {
                    if (collected.size >= maxFiles || remainingChars <= 200) break
                    val nextPrefix = if (prefix.isEmpty()) dirName else "$prefix/$dirName"
                    walk(dirId, nextPrefix, depth + 1)
                }
            }

            walk(rootDocId, "", 0)
            collected
        }
    }

    suspend fun writeFileInProjectTree(
        treeUri: Uri,
        relativePath: String,
        content: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanSegments = relativePath.trim('/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotBlank() && it != "." && it != ".." }
            require(cleanSegments.isNotEmpty()) { "Caminho de arquivo inválido." }

            var currentParentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            for (dirName in cleanSegments.dropLast(1)) {
                val existingDirId = findChildDocumentId(treeUri, currentParentDocId, dirName, wantDirectory = true)
                currentParentDocId = if (existingDirId != null) {
                    existingDirId
                } else {
                    val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentParentDocId)
                    val createdDirUri = DocumentsContract.createDocument(
                        resolver,
                        parentUri,
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        dirName
                    ) ?: throw IllegalStateException("Sem permissão de escrita para criar pasta \"$dirName\".")
                    DocumentsContract.getDocumentId(createdDirUri)
                }
            }

            val fileName = cleanSegments.last()
            val existingFileId = findChildDocumentId(treeUri, currentParentDocId, fileName, wantDirectory = false)
            val targetFileUri = if (existingFileId != null) {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, existingFileId)
            } else {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentParentDocId)
                val mime = guessProvisionMimeType(fileName)
                DocumentsContract.createDocument(resolver, parentUri, mime, fileName)
                    ?: throw IllegalStateException("Não foi possível criar \"$relativePath\" na pasta vinculada.")
            }

            val bytes = content.toByteArray(Charsets.UTF_8)
            resolver.openOutputStream(targetFileUri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: resolver.openOutputStream(targetFileUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Não foi possível gravar o conteúdo em \"$relativePath\".")

            targetFileUri
        }
    }

    suspend fun createProjectFilesInDownloads(
        projectName: String,
        files: List<ProvisionFileSpec>
    ): Result<List<CreatedDeviceFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeProject = projectName.trim()
                .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
                .trim('_')
                .ifBlank { "ProjetoEliza" }

            val created = mutableListOf<CreatedDeviceFile>()
            for (spec in files) {
                val cleanSegments = spec.relativePath.trim('/')
                    .split('/')
                    .map { it.trim() }
                    .filter { it.isNotBlank() && it != "." && it != ".." }
                if (cleanSegments.isEmpty()) continue

                val fileName = cleanSegments.last()
                val subPath = cleanSegments.dropLast(1).joinToString("/")
                val bytes = spec.content.toByteArray(Charsets.UTF_8)
                val preferredMime = guessProvisionMimeType(fileName)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val relDir = if (subPath.isEmpty()) {
                        "${Environment.DIRECTORY_DOWNLOADS}/ElizaAI/Projetos/$safeProject"
                    } else {
                        "${Environment.DIRECTORY_DOWNLOADS}/ElizaAI/Projetos/$safeProject/$subPath"
                    }
                    val itemUri = insertMediaStoreDownload(fileName, preferredMime, relDir)
                        ?: insertMediaStoreDownload(fileName, "text/plain", relDir)
                        ?: throw IllegalStateException("Não foi possível criar \"$fileName\" em Downloads.")

                    try {
                        resolver.openOutputStream(itemUri)?.use { out ->
                            out.write(bytes)
                            out.flush()
                        } ?: throw IllegalStateException("Erro ao gravar \"$fileName\".")
                        resolver.update(
                            itemUri,
                            ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                            null,
                            null
                        )
                    } catch (e: Exception) {
                        runCatching { resolver.delete(itemUri, null, null) }
                        throw e
                    }

                    created += CreatedDeviceFile(
                        uri = itemUri,
                        displayName = spec.relativePath,
                        mimeType = preferredMime,
                        locationDescription = "Downloads/ElizaAI/Projetos/$safeProject/${spec.relativePath}",
                        sizeBytes = bytes.size.toLong()
                    )
                } else {
                    val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
                    val rootDir = File(baseDir, "ElizaAI/Projetos/$safeProject")
                    val targetDir = if (subPath.isEmpty()) rootDir else File(rootDir, subPath)
                    targetDir.mkdirs()
                    val targetFile = File(targetDir, fileName)
                    targetFile.writeBytes(bytes)
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        targetFile
                    )
                    created += CreatedDeviceFile(
                        uri = uri,
                        displayName = spec.relativePath,
                        mimeType = preferredMime,
                        locationDescription = "Documentos/ElizaAI/Projetos/$safeProject/${spec.relativePath}",
                        sizeBytes = bytes.size.toLong()
                    )
                }
            }
            created
        }
    }

    private fun insertMediaStoreDownload(fileName: String, mimeType: String, relDir: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, relDir)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()
    }

    private fun findChildDocumentId(
        treeUri: Uri,
        parentDocId: String,
        targetName: String,
        wantDirectory: Boolean
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: continue
                val mime = cursor.getString(mimeCol) ?: ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (name == targetName && isDir == wantDirectory) {
                    return cursor.getString(idCol)
                }
            }
        }
        return null
    }

    private fun guessProvisionMimeType(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".md") -> "text/markdown"
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
            lower.endsWith(".xml") -> "text/xml"
            else -> "text/plain"
        }
    }

    suspend fun createTextFile(
        fileName: String,
        contentText: String
    ): Result<CreatedDeviceFile> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = fileName.trim().ifBlank { "nota_eliza.txt" }
            val mimeType = guessMimeTypeFromName(safeName).let { guessed ->
                if (guessed == "application/octet-stream") "text/plain" else guessed
            }
            val bytes = contentText.toByteArray(Charsets.UTF_8)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ElizaAI")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Não foi possível criar o arquivo em Downloads/ElizaAI.")

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IllegalStateException("Não foi possível gravar o conteúdo do arquivo.")

                    val finalizeValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, finalizeValues, null, null)
                } catch (e: Exception) {
                    runCatching { resolver.delete(itemUri, null, null) }
                    throw e
                }

                CreatedDeviceFile(
                    uri = itemUri,
                    displayName = safeName,
                    mimeType = mimeType,
                    locationDescription = "Downloads/ElizaAI/$safeName",
                    sizeBytes = bytes.size.toLong()
                )
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
                val targetDir = File(baseDir, "ElizaAI").apply { mkdirs() }
                var targetFile = File(targetDir, safeName)
                if (targetFile.exists()) {
                    val base = safeName.substringBeforeLast('.')
                    val ext = safeName.substringAfterLast('.', "txt")
                    targetFile = File(targetDir, "${base}_${System.currentTimeMillis()}.$ext")
                }
                targetFile.writeBytes(bytes)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetFile
                )
                CreatedDeviceFile(
                    uri = uri,
                    displayName = targetFile.name,
                    mimeType = mimeType,
                    locationDescription = "Documentos/ElizaAI/${targetFile.name}",
                    sizeBytes = bytes.size.toLong()
                )
            }
        }
    }

    private fun queryMetadata(uri: Uri): Pair<String, Long> {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "arquivo"
        var size = 0L
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    displayName = cursor.getString(nameIndex)
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        return displayName to size
    }

    private fun readUtf8Text(uri: Uri, maxChars: Int = MAX_TEXT_CHARS): String {
        resolver.openInputStream(uri)?.use { stream ->
            val reader = stream.bufferedReader(Charsets.UTF_8)
            val buffer = CharArray(4096)
            val sb = StringBuilder()
            var read = reader.read(buffer)
            while (read != -1 && sb.length < maxChars) {
                val toAppend = minOf(read, maxChars - sb.length)
                sb.append(buffer, 0, toAppend)
                read = reader.read(buffer)
            }
            if (read != -1) {
                sb.append("\n… [conteúdo truncado em $maxChars caracteres]")
            }
            return sb.toString()
        }
        throw IllegalStateException("Não foi possível abrir o arquivo para leitura.")
    }

    private fun readBytesLimited(uri: Uri): ByteArray {
        resolver.openInputStream(uri)?.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            var read = stream.read(buffer)
            while (read != -1) {
                total += read
                if (total > MAX_INLINE_BYTES) {
                    throw IllegalArgumentException("O arquivo excede o limite de 18 MB.")
                }
                out.write(buffer, 0, read)
                read = stream.read(buffer)
            }
            return out.toByteArray()
        }
        throw IllegalStateException("Não foi possível abrir o arquivo.")
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > MAX_IMAGE_DIMENSION) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun decodeVideoPayload(uri: Uri, mimeType: String): FilePayload.VideoDocument {
        val bytes = readBytesLimited(uri)
        val retriever = MediaMetadataRetriever()
        var preview: Bitmap? = null
        var durationLabel = "Vídeo"
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (durationMs > 0L) {
                val totalSec = durationMs / 1000L
                val min = totalSec / 60L
                val sec = totalSec % 60L
                durationLabel = String.format("%d:%02d", min, sec)
            }
            val rawFrame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (rawFrame != null) {
                val maxSide = max(rawFrame.width, rawFrame.height)
                preview = if (maxSide > 640) {
                    val scale = 640f / maxSide.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        rawFrame,
                        (rawFrame.width * scale).toInt().coerceAtLeast(1),
                        (rawFrame.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled !== rawFrame) rawFrame.recycle()
                    scaled
                } else {
                    rawFrame
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to extract video metadata", e)
        } finally {
            runCatching { retriever.release() }
        }
        return FilePayload.VideoDocument(
            bytes = bytes,
            mimeType = mimeType,
            previewFrame = preview,
            durationLabel = durationLabel
        )
    }

    private fun isTextLikeMimeType(mimeType: String, name: String): Boolean {
        if (mimeType.startsWith("text/")) return true
        if (mimeType in setOf(
                "application/json",
                "application/xml",
                "application/javascript",
                "application/x-javascript",
                "application/csv"
            )
        ) {
            return true
        }
        val lowerName = name.lowercase()
        if (lowerName in setOf("dockerfile", "makefile", ".gitignore", ".dockerignore", ".env", ".env.example", "procfile", "license")) {
            return true
        }
        val ext = lowerName.substringAfterLast('.', "")
        return ext in setOf(
            "txt", "md", "csv", "json", "xml", "html", "htm", "css", "scss", "js", "jsx",
            "ts", "tsx", "kt", "kts", "java", "py", "log", "yaml", "yml", "ini", "conf",
            "sql", "toml", "gradle", "properties", "sh", "bat", "ps1", "tf", "hcl",
            "dockerfile", "dart", "go", "rs", "rb", "php", "c", "cpp", "h", "cs",
            "swift", "vue", "svelte", "rules"
        )
    }

    private fun guessMimeTypeFromName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "txt", "log", "md" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            else -> "application/octet-stream"
        }
    }
}
