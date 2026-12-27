package com.yejing.artvault

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.util.UUID

class IssueFileProvider : FileProvider()

private const val SHARE_DIR = "issue-shares"
private const val DAY_MS = 86_400_000L

/** 只处理本应用专用的临时分享目录。留出接收方异步读取的时间。 */
internal fun expireIssueCopies(cache: File, now: Long = System.currentTimeMillis()) {
    val shares = File(cache, SHARE_DIR)
    if (!Files.isDirectory(shares.toPath(), NOFOLLOW_LINKS)) return
    for (batch in shares.listFiles().orEmpty()) {
        if (!Files.isDirectory(batch.toPath(), NOFOLLOW_LINKS) || now - batch.lastModified() < DAY_MS) continue
        batch.listFiles()?.forEach { if (Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS)) it.delete() }
        batch.delete()
    }
}

internal fun issueDirectory(root: File): File {
    val dir = ArtworkCommands.dir(root)
    check(Files.isDirectory(dir.parentFile!!.toPath(), NOFOLLOW_LINKS) &&
        Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS) && dir.canonicalFile.parentFile?.parentFile == root.canonicalFile)
    return dir
}

/** 保留异常文件的原始字节（包括无效编码），核对体检时的内容后才允许分享。 */
internal fun prepareIssueCopy(root: File, issue: HealthIssue, cache: File): File {
    val name = requireNotNull(issue.artworkFileName)
    val expected = requireNotNull(issue.failedRecord)
    require(issue.kind == "资料未能核验" && name.endsWith(".json") &&
        '/' !in name && '\\' !in name && !name.contains(".sync-conflict-", true))
    val source = File(issueDirectory(root), name)
    check(Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS) && source.length() == expected.size)
    val shares = File(cache, SHARE_DIR)
    shares.mkdirs()
    check(Files.isDirectory(shares.toPath(), NOFOLLOW_LINKS))
    val batch = File(shares, UUID.randomUUID().toString())
    check(batch.mkdir())
    val tmp = File(batch, "record.tmp")
    val copy = File(batch, name)
    try {
        Files.newInputStream(source.toPath(), NOFOLLOW_LINKS).use { input ->
            tmp.outputStream().use { out -> input.copyTo(out) }
        }
        check(tmp.length() == expected.size && fileDigest(tmp) == expected.digest)
        Files.move(tmp.toPath(), copy.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return copy
    } finally {
        tmp.delete()
        if (!copy.exists()) batch.delete()
    }
}

internal fun shareIssueCopy(ctx: Context, copy: File) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.issuefiles", copy)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(copy.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, "分享这份异常文件"))
}

/** 处理内部共享存储与 SD 卡。目录 URI 仅作导航，不向外授予稿库读写权限。 */
internal fun issueFolderIntent(ctx: Context, root: File): Intent {
    val dir = issueDirectory(root).canonicalFile
    val storage = checkNotNull(ctx.getSystemService(StorageManager::class.java))
    val volume = checkNotNull(storage.getStorageVolume(dir))
    val base = checkNotNull(volume.directory).canonicalFile
    check(dir.toPath().startsWith(base.toPath()))
    val id = if (volume.isPrimary) "primary" else checkNotNull(volume.uuid)
    val folder = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
        "$id:${dir.relativeTo(base).invariantSeparatorsPath}")
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder)
    }
}
