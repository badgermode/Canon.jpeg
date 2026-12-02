package com.canonlibrary.app.backup

import com.canonlibrary.app.data.GroupRepository
import androidx.room.withTransaction
import com.canonlibrary.app.data.SettingsRepository
import com.canonlibrary.app.data.db.BookmarkEntity
import com.canonlibrary.app.data.db.CanonDatabase
import com.canonlibrary.app.data.db.HighlightEntity
import com.canonlibrary.app.data.db.NoteEntity
import com.canonlibrary.app.data.db.VerseRefColumns
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/*
 * Backup file format ("canon-backup", version 1): a single JSON document with the
 * user's bookmarks, notes, highlights and preferences (including the reading
 * position). Bible texts are not included; they are re-imported from their
 * source files or restored from the built-in library.
 */

@Serializable
data class BackupRef(
    val collectionUid: String,
    val collectionName: String,
    val bookName: String,
    val bookOrdinal: Int = 0,
    val chapter: Int,
    val verseLabel: String,
    val verseSeq: Int = 0,
    val verseText: String = "",
    // 1.3: how the block is referred to (absent in older backups, which then read as verses)
    val sectionLabel: String? = null,
    val blockLabel: String? = null,
    val blockKind: String? = null,
) {
    fun toColumns() = VerseRefColumns(
        collectionUid, collectionName, bookName, bookOrdinal, chapter, verseLabel, verseSeq, verseText,
        sectionLabel, blockLabel, blockKind,
    )

    companion object {
        fun of(r: VerseRefColumns) = BackupRef(
            r.collectionUid, r.collectionName, r.bookName, r.bookOrdinal, r.chapter, r.verseLabel, r.verseSeq, r.verseText,
            r.sectionLabel, r.blockLabel, r.blockKind,
        )
    }
}

@Serializable
data class BackupBookmark(val uid: String, val ref: BackupRef, val createdAt: Long)

@Serializable
data class BackupNote(val uid: String, val ref: BackupRef, val body: String, val createdAt: Long, val updatedAt: Long)

@Serializable
data class BackupHighlight(val uid: String, val ref: BackupRef, val color: String, val createdAt: Long, val updatedAt: Long)

/** A collection of the user's making (1.3.2): its name and its texts, by their identifiers. */
@Serializable
data class BackupGroup(val uid: String, val name: String, val texts: List<String> = emptyList(), val createdAt: Long = 0)

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val formatVersion: Int = 1,
    val exportedAt: String,
    val app: String,
    val preferences: Map<String, String> = emptyMap(),
    val bookmarks: List<BackupBookmark> = emptyList(),
    val notes: List<BackupNote> = emptyList(),
    val highlights: List<BackupHighlight> = emptyList(),
    /** Added in 1.3.2; absent from older backups, and ignored by older versions of the app. */
    val collections: List<BackupGroup> = emptyList(),
) {
    companion object {
        const val FORMAT = "canon-backup"
    }
}

data class RestoreSummary(val bookmarks: Int, val notes: Int, val highlights: Int, val preferences: Boolean, val collections: Int = 0)

class BackupException(message: String) : Exception(message)

class BackupManager(private val db: CanonDatabase, private val settings: SettingsRepository, private val appVersion: String) {

    private val json = Json { prettyPrint = true; prettyPrintIndent = " "; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun createBackup(): String {
        val dao = db.annotationDao()
        val file = BackupFile(
            exportedAt = Instant.now().toString(),
            app = "Gospel $appVersion",
            preferences = settings.snapshot(),
            bookmarks = dao.getBookmarks().map { BackupBookmark(it.uid, BackupRef.of(it.ref), it.createdAt) },
            notes = dao.getNotes().map { BackupNote(it.uid, BackupRef.of(it.ref), it.body, it.createdAt, it.updatedAt) },
            highlights = dao.getHighlights().map { BackupHighlight(it.uid, BackupRef.of(it.ref), it.color, it.createdAt, it.updatedAt) },
            collections = GroupRepository(db).snapshot().map { (g, texts) -> BackupGroup(g.uid, g.name, texts, g.createdAt) },
        )
        return json.encodeToString(BackupFile.serializer(), file)
    }

    fun read(text: String): BackupFile {
        val file = try {
            json.decodeFromString(BackupFile.serializer(), text.removePrefix("﻿"))
        } catch (e: Exception) {
            throw BackupException("This file is not a Gospel backup (it could not be read).")
        }
        if (file.format != BackupFile.FORMAT) throw BackupException("This file is not a Gospel backup.")
        if (file.formatVersion > 1) throw BackupException("This backup was made by a newer version of Gospel.")
        return file
    }

    /**
     * Merges a backup into the current data. Items are matched by their unique id, so
     * restoring the same backup twice changes nothing; nothing existing is deleted.
     */
    suspend fun restore(file: BackupFile): RestoreSummary {
        val dao = db.annotationDao()
        var b = 0
        var n = 0
        var h = 0
        db.withTransaction {
            for (bm in file.bookmarks) {
                val ref = bm.ref.toColumns()
                val dup = dao.findBookmark(ref.collectionUid, ref.bookName, ref.chapter, ref.verseLabel)
                if (dup == null && dao.insertBookmark(BookmarkEntity(uid = bm.uid, ref = ref, createdAt = bm.createdAt)) != -1L) b++
            }
            for (note in file.notes) {
                val existing = dao.getNote(note.uid)
                if (existing == null || existing.updatedAt < note.updatedAt) {
                    dao.upsertNote(
                        NoteEntity(
                            id = existing?.id ?: 0, uid = note.uid, ref = note.ref.toColumns(), body = note.body,
                            createdAt = note.createdAt, updatedAt = note.updatedAt,
                        ),
                    )
                    n++
                }
            }
            for (hl in file.highlights) {
                val ref = hl.ref.toColumns()
                val existing = dao.findHighlight(ref.collectionUid, ref.bookName, ref.chapter, ref.verseLabel)
                if (existing == null || existing.updatedAt < hl.updatedAt) {
                    existing?.let { dao.deleteHighlight(it.uid) }
                    dao.upsertHighlight(
                        HighlightEntity(uid = hl.uid, ref = ref, color = hl.color, createdAt = hl.createdAt, updatedAt = hl.updatedAt),
                    )
                    h++
                }
            }
        }
        // collections: matched by identifier; an existing one only gains the texts it lacks
        val groups = GroupRepository(db)
        val g = file.collections.count { groups.merge(it.uid, it.name, it.texts, it.createdAt) }
        if (file.preferences.isNotEmpty()) settings.restore(file.preferences)
        return RestoreSummary(b, n, h, file.preferences.isNotEmpty(), g)
    }
}
