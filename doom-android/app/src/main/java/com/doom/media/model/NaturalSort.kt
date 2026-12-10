package com.doom.media.model

import kotlin.math.min

/**
 * True alphanumeric natural sort comparator.
 * Correctly orders: 1_arun < 1.3_sanjay < 2.0_ganesh < 2.1_asash < 10_dinesh.
 */
object NaturalSort {

    fun compare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val la = a.length
        val lb = b.length

        while (ia < la && ib < lb) {
            val ca = a[ia]
            val cb = b[ib]

            val da = ca.isDigit()
            val db = cb.isDigit()

            if (da && db) {
                var zeroCountA = 0
                while (ia < la && a[ia] == '0') {
                    zeroCountA++
                    ia++
                }
                var zeroCountB = 0
                while (ib < lb && b[ib] == '0') {
                    zeroCountB++
                    ib++
                }

                val startA = ia
                while (ia < la && a[ia].isDigit()) ia++
                val startB = ib
                while (ib < lb && b[ib].isDigit()) ib++

                val lenA = ia - startA
                val lenB = ib - startB

                if (lenA != lenB) return lenA.compareTo(lenB)

                for (k in 0 until lenA) {
                    val cmp = a[startA + k].compareTo(b[startB + k])
                    if (cmp != 0) return cmp
                }

                if (zeroCountA != zeroCountB) return zeroCountA.compareTo(zeroCountB)
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                ia++
                ib++
            }
        }
        return (la - ia).compareTo(lb - ib)
    }

    fun sortMedia(items: List<MediaRecord>, sort: SortOption): List<MediaRecord> {
        return when (sort) {
            SortOption.NATURAL_ASC -> items.sortedWith { x, y -> compare(x.name, y.name) }
            SortOption.NAME_DESC -> items.sortedWith { x, y -> compare(y.name, x.name) }
            SortOption.DATE_MODIFIED_DESC -> items.sortedByDescending { it.dateModified }
            SortOption.DATE_MODIFIED_ASC -> items.sortedBy { it.dateModified }
            SortOption.SIZE_DESC -> items.sortedByDescending { it.sizeBytes }
            SortOption.SIZE_ASC -> items.sortedBy { it.sizeBytes }
            SortOption.DURATION_DESC -> items.sortedByDescending { it.durationMs }
        }
    }

    private val primaryPriority = listOf(
        "camera",
        "screenshots",
        "download",
        "downloads",
        "whatsapp",
        "pictures",
        "instagram",
        "movies",
        "music",
        "documents"
    )

    fun isPrimaryFolderName(folderName: String, relativePath: String): Boolean {
        val lowerName = folderName.lowercase()
        val lowerRel = relativePath.lowercase()
        return primaryPriority.any { key ->
            lowerName == key ||
                lowerName.startsWith("whatsapp ") ||
                lowerRel.startsWith("dcim/camera") ||
                lowerRel.startsWith("pictures/screenshots") ||
                lowerRel.startsWith("android/media/com.whatsapp")
        }
    }

    fun organizeFolders(
        items: List<MediaRecord>,
        excludedFolderIds: Set<String>,
        customGroupOrder: List<String>,
        fileSort: SortOption
    ): OrganizedFolders {
        val active = items.filter { !it.isTrashed && !it.isVaulted && !excludedFolderIds.contains(it.folderId) }
        val byFolder = active.groupBy { it.folderId }

        val summaries = byFolder.map { (folderId, list) ->
            val first = list.first()
            val sorted = sortMedia(list, fileSort)
            val previews = sorted.filter {
                it.mediaType == MediaType.IMAGE || it.mediaType == MediaType.VIDEO || it.mediaType == MediaType.AUDIO
            }.take(4).ifEmpty { sorted.take(4) }

            FolderSummary(
                id = folderId,
                name = first.folderName,
                parentGroup = first.parentGroup,
                isSystemFolder = first.isSystemFolder,
                items = sorted,
                previewItems = previews,
                totalSizeBytes = sorted.sumOf { it.sizeBytes }
            )
        }

        val primary = summaries
            .filter { it.isSystemFolder }
            .sortedWith { a, b ->
                val idxA = primaryPriority.indexOfFirst { a.name.lowercase().contains(it) }.let { if (it == -1) 999 else it }
                val idxB = primaryPriority.indexOfFirst { b.name.lowercase().contains(it) }.let { if (it == -1) 999 else it }
                if (idxA != idxB) idxA.compareTo(idxB) else compare(a.name, b.name)
            }

        val local = summaries.filter { !it.isSystemFolder }
        val groupsMap = local.groupBy { it.parentGroup }
        val rankMap = customGroupOrder.withIndex().associate { (i, name) -> name to i }

        val sortedGroupNames = groupsMap.keys.sortedWith { g1, g2 ->
            val r1 = rankMap[g1]
            val r2 = rankMap[g2]
            when {
                r1 != null && r2 != null -> r1.compareTo(r2)
                r1 != null -> -1
                r2 != null -> 1
                else -> compare(g1, g2)
            }
        }

        val localGroups = sortedGroupNames.map { groupName ->
            val foldersInGroup = groupsMap[groupName].orEmpty().sortedWith { a, b -> compare(a.name, b.name) }
            LocalFolderGroup(groupName = groupName, folders = foldersInGroup)
        }

        val allOrdered = primary + localGroups.flatMap { it.folders }
        return OrganizedFolders(
            primaryFolders = primary,
            localGroups = localGroups,
            allOrderedFolders = allOrdered
        )
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format("%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format("%.2f GB", gb)
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val totalSec = ms / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format("%d:%02d:%02d", h, m, s)
        } else {
            String.format("%d:%02d", m, s)
        }
    }

    fun remainingTrashDays(expiresAtMs: Long?, nowMs: Long = System.currentTimeMillis()): Int {
        if (expiresAtMs == null) return 30
        val diff = expiresAtMs - nowMs
        if (diff <= 0L) return 0
        return min(30, ((diff + 86_399_999L) / 86_400_000L).toInt())
    }
}
