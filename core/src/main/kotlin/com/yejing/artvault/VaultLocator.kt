package com.yejing.artvault

import java.io.File

object VaultLocator {

    /** 一个目录算不算库：有 meta/artworks */
    fun isVault(dir: File): Boolean = File(dir, "meta/artworks").isDirectory

    /** 在指定目录初始化一个空稿仓（创建基础目录、空 taxonomy.json 与 .nomedia） */
    fun initVault(dir: File): Boolean = runCatching {
        if (isVault(dir)) return true
        val artworks = File(dir, "meta/artworks")
        val artists = File(dir, "meta/artists")
        val avatars = File(dir, "meta/avatars")
        val blobs = File(dir, "blobs")
        val thumbs = File(dir, "thumbs")
        listOf(artworks, artists, avatars, blobs, thumbs).forEach {
            if (!it.isDirectory && !it.mkdirs()) return false
        }
        val tax = File(dir, "meta/taxonomy.json")
        if (!tax.isFile) {
            check(writeJsonChecked(tax, org.json.JSONObject().put("version", 1)
                .put("worlds", org.json.JSONArray()).put("characters", org.json.JSONArray()), null))
        }
        File(blobs, ".nomedia").apply { if (!exists()) createNewFile() }
        File(thumbs, ".nomedia").apply { if (!exists()) createNewFile() }
        isVault(dir)
    }.getOrDefault(false)
}
