package com.yejing.artvault

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import java.io.File

/**
 * Android 端对 `:core` 对象的薄扩展层，保证现有 Android 页面无需改动任何调用签名。
 */

fun LibraryCache.tryLoad(ctx: Context, root: File, artworksDir: File): List<Art>? =
    tryLoad(ctx.cacheDir, root, artworksDir)

fun LibraryCache.save(ctx: Context, root: File, artworksDir: File, arts: List<Art>) =
    save(ctx.cacheDir, root, artworksDir, arts)

fun ArtistLink.open(ctx: Context, url: String): Boolean = runCatching {
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    true
}.getOrDefault(false)

fun FilterPresets.load(prefs: Prefs): List<FilterPreset> = decode(prefs.filterPresets)

fun FilterPresets.save(prefs: Prefs, list: List<FilterPreset>) {
    prefs.filterPresets = encode(list.take(MAX))
}

fun VaultLocator.candidates(): List<File> {
    val ext = Environment.getExternalStorageDirectory()
    val parents = listOf("", "Pictures", "DCIM", "Download", "Documents")
    return parents.map { p ->
        if (p.isEmpty()) File(ext, "ArtVault") else File(ext, "$p/ArtVault")
    }
}

fun VaultLocator.autoFind(): File? = candidates().firstOrNull { it.isDirectory && isVault(it) }

fun VaultLocator.scanShallow(): List<File> {
    val ext = Environment.getExternalStorageDirectory()
    val out = ArrayList<File>()
    val tops = ext.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return out
    for (t in tops) {
        if (isVault(t)) out.add(t)
        val subs = t.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: continue
        for (s in subs) if (isVault(s)) out.add(s)
    }
    return out
}

/** 演示数据：首次启动把 assets/demo 解到 cache，之后当普通库目录读。 */
object Demo {
    private const val MARK = ".ok.v4"

    fun ensure(ctx: Context): File {
        val dir = File(ctx.cacheDir, "demo")
        val mark = File(dir, MARK)
        if (mark.exists()) return dir

        dir.deleteRecursively()
        copyAssetTree(ctx, "demo", dir)
        mark.createNewFile()
        return dir
    }

    private fun copyAssetTree(ctx: Context, src: String, dst: File) {
        val children = ctx.assets.list(src).orEmpty()
        if (children.isEmpty()) {
            runCatching {
                dst.parentFile?.mkdirs()
                ctx.assets.open(src).use { i ->
                    dst.outputStream().use { o -> i.copyTo(o, 64 * 1024) }
                }
            }
        } else {
            dst.mkdirs()
            children.forEach { copyAssetTree(ctx, "$src/$it", File(dst, it)) }
        }
    }
}
