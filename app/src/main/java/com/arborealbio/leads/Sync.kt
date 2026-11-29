package com.arborealbio.leads

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val BATCH = 25

/** Sends unsynced leads in small batches. Leads are never deleted from the phone. */
object Sync {
    private val running = AtomicBoolean(false)
    @Volatile var status = "Not synced yet in this session"
        private set

    fun start(db: Db, url: String, key: String, done: () -> Unit): Boolean {
        if (!running.compareAndSet(false, true)) return false
        status = "Syncing..."
        thread {
            status = try {
                run(db, url, key)
            } catch (e: Exception) {
                "Sync failed, will retry: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                running.set(false)
            }
            done()
        }
        return true
    }

    private fun run(db: Db, url: String, key: String): String {
        var sent = 0
        while (true) {
            val batch = db.unsynced(BATCH)
            if (batch.isEmpty()) return if (sent == 0) "Nothing waiting to sync" else "Synced $sent leads"
            val leads = JSONArray()
            for (lead in batch) leads.put(JSONObject(lead.filterKeys { it != "sync_status" } as Map<*, *>))
            val text = Http.postJson(url, JSONObject().put("key", key).put("leads", leads).toString())
            val reply = try {
                JSONObject(text)
            } catch (e: org.json.JSONException) {
                return "Sync failed: unexpected reply. Check the link and deployment access."
            }
            if (!reply.optBoolean("ok")) return when (reply.optString("error")) {
                "unauthorised" -> "Sync failed: wrong sync key"
                "busy" -> "Sheet is busy, will retry"
                else -> "Sync failed, will retry: ${reply.optString("error")}"
            }
            val ids = reply.getJSONArray("accepted")
            val accepted = (0 until ids.length()).map { ids.getString(it) }.toSet()
            var marked = 0
            // A lead edited while it was uploading stays unsynced and is sent again.
            for (lead in batch) if (lead["id"] in accepted) marked += db.markSynced(lead.getValue("id"), lead.getValue("updated_at"))
            sent += marked
            if (marked == 0) return "Some leads are still waiting, will retry"
        }
    }
}
