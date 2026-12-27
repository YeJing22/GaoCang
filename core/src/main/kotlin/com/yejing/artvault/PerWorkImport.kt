package com.yejing.artvault

import org.json.JSONArray
import java.io.File

/** 跳过重复图或写入失败后，成功项依然要对应原表单，供回写关联和核对金额。 */
data class PerWorkImport(
    val result: ImportResult,
    val createdByIndex: Map<Int, String>,
    val entered: Long?,
)

/** 每件绑定自己的表单和版本，去重仅影响入库的图片，不改动任何一件的金额。 */
fun <T> commitPerWorkForms(
    root: File,
    entries: List<Pair<List<T>, ImportForm>>,
    artists: ArtistBook,
    tags: TagBook,
    knownBlobs: Set<String>,
    tax: Taxonomy? = null,
    store: (T) -> StoredBlob,
): PerWorkImport {
    File(root, "meta/artworks").mkdirs()
    val seen = hashSetOf<String>()
    var failed = 0
    var skipped = 0
    var firstErr: String? = null
    val importer = ArtworkImporter(root, tax)
    val created = linkedMapOf<Int, String>()
    var totalVersions = 0
    val now = Dates.now()

    for ((index, entry) in entries.withIndex()) {
        val (items, form) = entry
        val stored = mutableListOf<StoredBlob>()
        for (item in items) {
            runCatching { store(item) }
                .onSuccess { blob ->
                    if (blob.sha !in knownBlobs && seen.add(blob.sha)) {
                        stored += blob
                    } else {
                        skipped++
                    }
                }
                .onFailure {
                    VaultLog.failure("分组导入 · 保存原图", it)
                    failed++
                    if (firstErr == null) firstErr = it.message ?: it::class.simpleName
                }
        }
        if (stored.isEmpty()) continue

        runCatching {
            val (artistIds, shares, tagIds) = resolveFormEntities(form, artists, tags)
            val versions = JSONArray()
            stored.forEachIndexed { idx, blob ->
                val label = if (stored.size > 1) versionLabelForName(blob.srcName) else null
                versions.put(blob.toVersionJson(primary = idx == 0, label = label))
            }
            val id = newId()
            val row = newArtJson(
                id = id,
                form = form,
                artistId = artistIds.firstOrNull(),
                tagIds = tagIds,
                now = now,
                price = form.priceTotal,
                versions = versions,
                artistIds = artistIds,
                artistPrices = shares,
            )
            created[index] = importer.create(row)
            totalVersions += stored.size
        }.onFailure {
            VaultLog.failure("分组导入 · 写入稿件", it)
            failed++
            if (firstErr == null) firstErr = it.message ?: "写入失败"
        }
    }

    val result = ImportResult(
        done = created.size,
        failed = failed,
        firstError = firstErr,
        skipped = skipped,
        versions = if (totalVersions > created.size) totalVersions else 0,
        createdIds = created.values.toList(),
    )
    val prices = created.keys.mapNotNull { index ->
        entries[index].second.takeIf { it.kind == ArtKind.Artwork }?.priceTotal
    }
    return PerWorkImport(result, created, prices.takeIf { it.isNotEmpty() }?.sum())
}
