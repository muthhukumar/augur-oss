package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.HomeDao
import javax.inject.Inject

/**
 * The main dock, stored as `AppMeta.pinnedSlot` (0-based). Home and Settings → Home both write it
 * here. The layout's dock size decides how many slots show; a pin past it stays stored, so making
 * the dock bigger again brings it back.
 */
class DockStore @Inject constructor(private val homeDao: HomeDao, private val catalog: AppCatalog) {
    /** Writes the whole dock: [pkgs] by slot (null = empty). Apps not in it are unpinned. */
    suspend fun write(pkgs: List<String?>) {
        val apps = catalog.apps.value.associateBy { it.pkg }
        val meta = homeDao.appMetaList().associateBy { it.pkg }
        for (m in meta.values) if (m.pinnedSlot != null && m.pkg !in pkgs) homeDao.upsertAppMeta(m.copy(pinnedSlot = null))
        pkgs.forEachIndexed { slot, pkg ->
            pkg ?: return@forEachIndexed
            val a = apps[pkg]
            val old = meta[pkg] ?: AppMeta(pkg, a?.label ?: pkg, a?.installedTs ?: 0L, null, false, emptyList())
            if (old.pinnedSlot != slot) homeDao.upsertAppMeta(old.copy(pinnedSlot = slot))
        }
    }

    /** The stored dock as [size] slots. */
    fun slots(meta: List<AppMeta>, size: Int): List<String?> = List(size) { slot -> meta.firstOrNull { it.pinnedSlot == slot }?.pkg }
}
