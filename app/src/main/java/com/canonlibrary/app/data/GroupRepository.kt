package com.canonlibrary.app.data

import androidx.room.withTransaction
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.CollectionEntity
import com.canonlibrary.app.data.db.TextGroupEntity
import com.canonlibrary.app.data.db.TextGroupMemberEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

/**
 * A collection of the user's making, with the texts in it that are installed, in the library's
 * order. [memberUids] also holds texts that are not installed at the moment (removed, not yet
 * reinstalled): they come back into the collection when the text does.
 */
data class TextGroup(
    val id: Long,
    val uid: String,
    val name: String,
    val texts: List<CollectionEntity>,
    val memberUids: Set<String>,
)

/** The user's own collections of texts (1.3.2): named groups shown on the home screen. */
class GroupRepository(private val db: CanonDatabase) {
    private val dao = db.groupDao()

    /** The collections, in the order they were made, each with its texts in [library]'s order. */
    fun groups(library: Flow<List<CollectionEntity>>): Flow<List<TextGroup>> =
        combine(dao.observeGroups(), dao.observeMembers(), library) { groups, members, texts ->
            val byGroup = members.groupBy { it.groupId }
            groups.map { g ->
                val uids = byGroup[g.id].orEmpty().map { it.collectionUid }.toSet()
                TextGroup(g.id, g.uid, g.name, texts.filter { it.uid in uids }, uids)
            }
        }

    /** Makes a collection; [uid] is given only for the app's own default collections (fixed, so backups merge with them). */
    suspend fun create(
        name: String,
        collectionUids: List<String>,
        now: Long = System.currentTimeMillis(),
        uid: String = "g-" + UUID.randomUUID(),
    ): TextGroupEntity =
        db.withTransaction {
            val group = TextGroupEntity(uid = uid, name = name.trim(), sortOrder = dao.maxSortOrder() + 1, createdAt = now)
            val id = dao.insertGroup(group)
            dao.insertMembers(collectionUids.distinct().map { TextGroupMemberEntity(id, it, now) })
            group.copy(id = id)
        }

    suspend fun rename(id: Long, name: String) = dao.renameGroup(id, name.trim())

    /** Makes [collectionUids] the texts of collection [id]. */
    suspend fun setTexts(id: Long, collectionUids: List<String>) = dao.setMembers(id, collectionUids, System.currentTimeMillis())

    /** Removes a collection; its texts stay in the library. */
    suspend fun delete(id: Long) = dao.deleteGroup(id)

    suspend fun exists(uid: String): Boolean = dao.getGroupByUid(uid) != null

    /** Puts one text into exactly the collections [groupIds], adding or removing it as needed. */
    suspend fun setGroupsOf(collectionUid: String, groupIds: Set<Long>) = db.withTransaction {
        val now = System.currentTimeMillis()
        val current = dao.getMembershipsOf(collectionUid).map { it.groupId }.toSet()
        for (g in current - groupIds) dao.deleteMember(g, collectionUid)
        dao.insertMembers((groupIds - current).map { TextGroupMemberEntity(it, collectionUid, now) })
    }

    /** Every collection with all its member texts' identifiers (for backups). */
    suspend fun snapshot(): List<Pair<TextGroupEntity, List<String>>> =
        dao.getGroups().map { g -> g to dao.getMembers(g.id).map { it.collectionUid } }

    /**
     * Adds a collection from a backup, or the texts missing from it if it already exists (matched by
     * its identifier). Returns true if a new collection was made. Nothing is ever removed.
     */
    suspend fun merge(uid: String, name: String, collectionUids: List<String>, createdAt: Long): Boolean = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = dao.getGroupByUid(uid)
        val id = existing?.id ?: dao.insertGroup(
            TextGroupEntity(uid = uid, name = name.trim().ifBlank { "Collection" }, sortOrder = dao.maxSortOrder() + 1, createdAt = createdAt),
        )
        dao.insertMembers(collectionUids.distinct().map { TextGroupMemberEntity(id, it, now) })
        existing == null
    }
}
