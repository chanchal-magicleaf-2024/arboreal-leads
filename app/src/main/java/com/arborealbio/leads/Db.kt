package com.arborealbio.leads

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Column order here is also the CSV column order. */
val COLUMNS = listOf(
    "id", "created_at", "updated_at", "event", "staff", "name", "company", "designation",
    "phone", "email", "visitor_type", "interests", "priority", "next_steps", "consent",
    "consent_text", "consent_at", "remarks", "sync_status"
)

class Db(context: Context) : SQLiteOpenHelper(context, "leads.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
        // Write each saved lead fully to storage before reporting success.
        db.execSQL("PRAGMA synchronous=FULL")
    }

    override fun onCreate(db: SQLiteDatabase) {
        val cols = COLUMNS.drop(1).joinToString(",") { "$it TEXT NOT NULL DEFAULT ''" }
        db.execSQL("CREATE TABLE leads (id TEXT PRIMARY KEY, $cols, phone_key TEXT, email_key TEXT)")
        db.execSQL("CREATE INDEX i_phone ON leads(phone_key)")
        db.execSQL("CREATE INDEX i_email ON leads(email_key)")
        db.execSQL("CREATE INDEX i_created ON leads(created_at)")
    }

    // Version 1 has no upgrades. Future versions must migrate data, never drop the table.
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun values(lead: Map<String, String>) = ContentValues().apply {
        for (c in COLUMNS) put(c, lead[c] ?: "")
        put("phone_key", Logic.phoneKey(lead["phone"] ?: ""))
        put("email_key", Logic.emailKey(lead["email"] ?: ""))
    }

    /** Throws if the write fails, so the form is kept on screen. */
    fun save(lead: Map<String, String>, isNew: Boolean) {
        if (isNew) {
            writableDatabase.insertOrThrow("leads", null, values(lead))
        } else {
            val n = writableDatabase.update("leads", values(lead), "id=?", arrayOf(lead["id"]))
            check(n == 1) { "Lead not found" }
        }
    }

    private fun read(c: Cursor): Map<String, String> =
        COLUMNS.associateWith { c.getString(c.getColumnIndexOrThrow(it)) ?: "" }

    private fun query(where: String?, args: Array<String>?, limit: String?): List<Map<String, String>> {
        readableDatabase.query("leads", null, where, args, null, null, "created_at DESC", limit).use { c ->
            val out = ArrayList<Map<String, String>>()
            while (c.moveToNext()) out.add(read(c))
            return out
        }
    }

    fun get(id: String): Map<String, String>? = query("id=?", arrayOf(id), null).firstOrNull()

    fun search(text: String): List<Map<String, String>> {
        if (text.isBlank()) return query(null, null, "200")
        val q = "%" + text.trim() + "%"
        return query("name LIKE ? OR company LIKE ? OR phone LIKE ? OR email LIKE ?", arrayOf(q, q, q, q), "200")
    }

    fun findDuplicate(id: String, phone: String, email: String): Map<String, String>? {
        val p = Logic.phoneKey(phone)
        val e = Logic.emailKey(email)
        return query(
            "id<>? AND ((?<>'' AND phone_key=?) OR (?<>'' AND email_key=?))",
            arrayOf(id, p, p, e, e), "1"
        ).firstOrNull()
    }

    fun unsynced(limit: Int): List<Map<String, String>> {
        readableDatabase.query("leads", null, "sync_status<>?", arrayOf("Synced"), null, null,
            "created_at ASC", limit.toString()).use { c ->
            val out = ArrayList<Map<String, String>>()
            while (c.moveToNext()) out.add(read(c))
            return out
        }
    }

    fun unsyncedCount(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM leads WHERE sync_status<>'Synced'", null
    ).use { it.moveToFirst(); it.getInt(0) }

    /** Marks a lead only if it has not changed since it was sent. */
    fun markSynced(id: String, sentVersion: String): Int = writableDatabase.update(
        "leads", ContentValues().apply { put("sync_status", "Synced") },
        "id=? AND updated_at=?", arrayOf(id, sentVersion)
    )

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM leads", null).use {
        it.moveToFirst(); it.getInt(0)
    }

    /** Streams every lead, oldest first. Returns the number written. */
    fun forEach(action: (Map<String, String>) -> Unit): Int {
        readableDatabase.query("leads", null, null, null, null, null, "created_at ASC").use { c ->
            var n = 0
            while (c.moveToNext()) { action(read(c)); n++ }
            return n
        }
    }
}
