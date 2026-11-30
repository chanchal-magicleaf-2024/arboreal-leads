package com.arborealbio.leads

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private const val EXPORT_REQUEST = 1
private const val RETRY_MS = 60000L
private const val CAMERA_REQUEST = 2
private const val AI_LIMIT_MS = 12000
private const val MODE_ONLINE = "Online AI (offline backup)"
private const val MODE_OFFLINE = "Offline only"
private const val DEFAULT_PRODUCTS = "Product A, Product B, Product C, Other"
private const val CONSENT = "I agree that Arboreal may contact me about its products by phone, WhatsApp or email."
private val VISITOR_TYPES = listOf("Brand", "Manufacturer", "Distributor", "Supplier", "Other")
private val PRIORITIES = listOf("Hot", "Warm", "Cold")
private val NEXT_STEPS = listOf("Sample", "Quote", "Meeting", "Send catalogue")
private val TEXT_FIELDS = listOf("name", "company", "designation", "phone", "email", "remarks")

class MainActivity : Activity() {
    private lateinit var db: Db
    private val prefs by lazy { getSharedPreferences("app", Context.MODE_PRIVATE) }
    private var screen = "form"

    private val handler = Handler(Looper.getMainLooper())
    private var syncLabel: TextView? = null
    private val retry = object : Runnable {
        override fun run() {
            syncNow(false)
            // A random delay stops all phones from retrying at the same moment.
            handler.postDelayed(this, RETRY_MS + (Math.random() * 30000).toLong())
        }
    }

    // Current form
    private var editingId: String? = null
    private val inputs = HashMap<String, EditText>()
    private var visitorGroup: RadioGroup? = null
    private var priorityGroup: RadioGroup? = null
    private var interestBoxes = listOf<CheckBox>()
    private var nextBoxes = listOf<CheckBox>()
    private var consentBox: CheckBox? = null
    private var saving = false

    // Card scanning. The new lead's ID is chosen early so its photo can carry the same name.
    private var scanning = false
    private var cardText = ""
    private var scanNote = ""
    private var scanLabel: TextView? = null
    private var skipButton: Button? = null
    private var online: OnlineScan? = null

    /** One online scan that is waiting for the AI, the offline reader, or the time limit. */
    private class OnlineScan(val id: String) {
        val chooser = ScanChooser()
        val started = System.currentTimeMillis()
        var timeout: Runnable? = null
    }
    private val autoFilled = HashMap<String, String>()
    private val cardDir by lazy { File(filesDir, "cards").apply { mkdirs() } }
    private val captureFile by lazy { File(cardDir, "capture.jpg") }

    private fun newLeadId(): String =
        prefs.getString("new_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("new_id", it).commit()
        }

    private fun photoOf(id: String) = File(cardDir, "$id.jpg")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = Db(this)
        if (prefs.getString("staff", "").isNullOrBlank()) showSetup() else showForm(null)
    }

    /** Keeps a half-typed new lead if a call or app switch interrupts. */
    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(retry)
        saveDraft()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, 3000)
    }

    private fun saveDraft() {
        if (screen == "form" && editingId == null) {
            prefs.edit().putString("draft", JSONObject(collect() as Map<*, *>).toString()).commit()
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        when {
            screen == "form" && editingId != null -> showList()
            screen == "list" || (screen == "setup" && !prefs.getString("staff", "").isNullOrBlank()) -> showForm(null)
            else -> super.onBackPressed()
        }
    }

    // ---------- small view helpers ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun page(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
            isFocusableInTouchMode = true
        }
        setContentView(ScrollView(this).apply { addView(box) })
        return box
    }

    private fun LinearLayout.label(text: String, size: Float = 14f): TextView =
        TextView(context).also {
            it.text = text; it.textSize = size; it.setPadding(0, dp(12), 0, dp(4)); addView(it)
        }

    private fun LinearLayout.field(hint: String, type: Int): EditText =
        EditText(context).also {
            it.hint = hint; it.inputType = type; it.textSize = 18f
            it.filters = arrayOf(android.text.InputFilter.LengthFilter(1000))
            addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    private fun LinearLayout.button(text: String, onClick: () -> Unit): Button =
        Button(context).also {
            it.text = text; it.setOnClickListener { _ -> onClick() }
            addView(it, ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
        }

    private fun LinearLayout.radios(options: List<String>, selected: String): RadioGroup {
        val group = RadioGroup(context)
        val all = if (selected.isNotEmpty() && selected !in options) options + selected else options
        for (o in all) {
            val b = RadioButton(context)
            b.id = View.generateViewId(); b.text = o; b.textSize = 17f; b.minHeight = dp(44)
            group.addView(b)
            if (o == selected) group.check(b.id)
        }
        addView(group)
        return group
    }

    private fun LinearLayout.checks(options: List<String>, selected: String): List<CheckBox> {
        val chosen = selected.split("; ").filter { it.isNotEmpty() }
        return (options + chosen).distinct().map { o ->
            CheckBox(context).also {
                it.text = o; it.textSize = 17f; it.minHeight = dp(44)
                it.isChecked = o in chosen; addView(it)
            }
        }
    }

    private fun picked(g: RadioGroup?): String =
        (g?.findViewById(g.checkedRadioButtonId) as? RadioButton)?.text?.toString() ?: ""

    private fun picked(boxes: List<CheckBox>) = boxes.filter { it.isChecked }.joinToString("; ") { it.text }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun hideKeyboard() {
        val v = currentFocus ?: return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    // ---------- screens ----------

    private fun showSetup() {
        screen = "setup"
        title = "Setup"
        val p = page()
        p.label("Staff name")
        val staff = p.field("Your name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        staff.setText(prefs.getString("staff", ""))
        p.label("Event name")
        val event = p.field("Event name", InputType.TYPE_CLASS_TEXT)
        event.setText(prefs.getString("event", "Arboreal Event"))
        p.label("Product interest options (separate with commas)")
        val products = p.field("Products", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        products.setText(prefs.getString("products", DEFAULT_PRODUCTS))
        p.label("Google script link (ends in /exec), used for Sheets sync and Online AI. Leave blank to work offline.")
        val url = p.field("https://script.google.com/...", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        url.setText(prefs.getString("sync_url", ""))
        p.label("Sync key")
        val key = p.field("Sync key", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        key.setText(prefs.getString("sync_key", ""))
        p.button("SAVE SETUP") {
            val s = staff.text.toString().trim()
            val e = event.text.toString().trim()
            val u = url.text.toString().trim()
            val k = key.text.toString().trim()
            if (s.isEmpty() || e.isEmpty()) toast("Enter the staff and event names")
            else if (u.isNotEmpty() && (!Http.validSyncUrl(u) || k.isEmpty())) {
                toast("Enter the full /exec link and the sync key, or leave the link blank")
            } else {
                prefs.edit().putString("sync_url", u).putString("sync_key", k).commit()
                prefs.edit().putString("staff", s).putString("event", e)
                    .putString("products", products.text.toString()).commit()
                hideKeyboard(); showForm(null)
            }
        }
    }

    private fun draft(): Map<String, String> {
        val raw = prefs.getString("draft", null) ?: return emptyMap()
        return try {
            val j = JSONObject(raw)
            j.keys().asSequence().associateWith { j.getString(it) }
        } catch (e: org.json.JSONException) {
            emptyMap()
        }
    }

    private fun showForm(lead: Map<String, String>?) {
        screen = "form"
        editingId = lead?.get("id")
        saving = false
        val v = lead ?: draft()
        title = if (lead == null) formTitle() else "Edit lead"
        syncLabel = null
        inputs.clear()
        val p = page()
        p.requestFocus()

        scanLabel = null
        skipButton = null
        if (lead == null) {
            p.label("Card scan mode", 16f)
            val offlineOnly = prefs.getString("scan_mode", "online") == "offline"
            val modes = p.radios(listOf(MODE_ONLINE, MODE_OFFLINE), if (offlineOnly) MODE_OFFLINE else MODE_ONLINE)
            modes.setOnCheckedChangeListener { g, _ ->
                prefs.edit().putString("scan_mode", if (picked(g) == MODE_OFFLINE) "offline" else "online").commit()
            }
            p.button("SCAN CARD") { openCamera() }
            skipButton = p.button("USE OFFLINE RESULT NOW") { skipOnline() }
            skipButton?.visibility = if (online != null) View.VISIBLE else View.GONE
            scanLabel = p.label(scanNote, 16f)
            p.button("READ HINDI (same photo)") { readCard(newLeadId(), true) }
            p.button("SHOW PHOTO AND CARD TEXT") { showCard(newLeadId()) }
            p.button("SAVED LEADS / EXPORT") { keepDraftAndShowList() }
        } else if (photoOf(lead.getValue("id")).exists()) {
            p.button("SHOW CARD PHOTO") { showCard(lead.getValue("id")) }
        }

        val words = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        val specs = listOf(
            Triple("name", "Name *", words),
            Triple("company", "Company", words),
            Triple("designation", "Designation", words),
            Triple("phone", "Phone (phone or email required)", InputType.TYPE_CLASS_PHONE),
            Triple("email", "Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        )
        for ((key, hint, type) in specs) {
            inputs[key] = p.field(hint, type).apply { setText(v[key] ?: "") }
        }
        p.label("Priority *", 18f)
        priorityGroup = p.radios(PRIORITIES, v["priority"] ?: "")
        p.label("Visitor type", 18f)
        visitorGroup = p.radios(VISITOR_TYPES, v["visitor_type"] ?: "")
        p.label("Product interest", 18f)
        interestBoxes = p.checks(
            Logic.parseOptions(prefs.getString("products", DEFAULT_PRODUCTS) ?: ""), v["interests"] ?: ""
        )
        p.label("Next step", 18f)
        nextBoxes = p.checks(NEXT_STEPS, v["next_steps"] ?: "")
        p.label("Consent (ask the visitor)", 18f)
        consentBox = CheckBox(this).apply {
            text = CONSENT; textSize = 16f; isChecked = v["consent"] == "Yes"
        }
        p.addView(consentBox)
        inputs["remarks"] = p.field("Remarks", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
            .apply { setText(v["remarks"] ?: "") }

        p.button(if (lead == null) "SAVE & NEXT" else "SAVE CHANGES") { trySave(lead) }
        if (lead == null) {
            p.button("CLEAR FORM") {
                AlertDialog.Builder(this).setMessage("Clear this unsaved lead?")
                    .setPositiveButton("Clear") { _, _ ->
                        cancelOnline()
                        scanNote = ""
                        photoOf(newLeadId()).delete()
                        prefs.edit().remove("draft").remove("new_id").commit()
                        autoFilled.clear(); cardText = ""
                        showForm(null)
                    }
                    .setNegativeButton("Keep", null).show()
            }
            p.label("${prefs.getString("staff", "")} · ${prefs.getString("event", "")}")
            p.button("CHANGE SETUP") { saveDraft(); showSetup() }
        }
    }

    private fun keepDraftAndShowList() {
        saveDraft(); hideKeyboard(); showList()
    }

    private fun collect(): Map<String, String> {
        val m = HashMap<String, String>()
        for (k in TEXT_FIELDS) m[k] = inputs[k]?.text?.toString()?.trim() ?: ""
        m["priority"] = picked(priorityGroup)
        m["visitor_type"] = picked(visitorGroup)
        m["interests"] = picked(interestBoxes)
        m["next_steps"] = picked(nextBoxes)
        m["consent"] = if (consentBox?.isChecked == true) "Yes" else "No"
        return m
    }

    private fun trySave(old: Map<String, String>?) {
        if (saving) return
        if (scanning && old == null) { toast("Still reading the card"); return }
        val m = collect()
        val problem = Logic.validate(m.getValue("name"), m.getValue("phone"), m.getValue("email"), m.getValue("priority"))
        if (problem != null) { toast(problem); return }
        saving = true
        val dup = db.findDuplicate(old?.get("id") ?: "", m.getValue("phone"), m.getValue("email"))
        if (dup == null) { commit(m, old); return }
        AlertDialog.Builder(this)
            .setTitle("Possible duplicate on this phone")
            .setMessage("${dup["name"]}\n${dup["company"]}\n${dup["phone"]}\n${dup["email"]}")
            .setPositiveButton("Save anyway") { _, _ -> commit(m, old) }
            .setNegativeButton("Go back") { _, _ -> saving = false }
            .setOnCancelListener { saving = false }
            .show()
    }

    private fun commit(m: Map<String, String>, old: Map<String, String>?) {
        // Stored in UTC with milliseconds, so versions compare correctly across phones.
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        val previous = old?.get("updated_at")?.let { format.parse(it)?.time } ?: 0L
        val now = format.format(Date(Logic.nextVersion(System.currentTimeMillis(), previous)))
        val lead = HashMap<String, String>(old ?: emptyMap())
        lead.putAll(m)
        if (old == null) {
            lead["id"] = newLeadId()
            lead["created_at"] = now
            lead["event"] = prefs.getString("event", "") ?: ""
            lead["staff"] = prefs.getString("staff", "") ?: ""
        }
        lead["updated_at"] = now
        lead["sync_status"] = "Not synced"
        if (m["consent"] != "Yes") {
            lead["consent_text"] = ""; lead["consent_at"] = ""
        } else if (old?.get("consent") != "Yes") {
            lead["consent_text"] = CONSENT; lead["consent_at"] = now
        }
        try {
            db.save(lead, old == null)
        } catch (e: Exception) {
            saving = false
            AlertDialog.Builder(this).setTitle("NOT SAVED")
                .setMessage("Keep this screen open and check phone storage.\n${e.message}")
                .setPositiveButton("OK", null).show()
            return
        }
        hideKeyboard()
        toast("Saved on this phone")
        if (old == null) {
            prefs.edit().remove("draft").remove("new_id").commit()
            autoFilled.clear(); cardText = ""; scanNote = ""
            showForm(null)
        } else showList()
        syncNow(false)
    }

    private fun formTitle() = "New lead · ${db.count()} saved, ${db.unsyncedCount()} unsynced"

    private fun syncNow(manual: Boolean) {
        val url = prefs.getString("sync_url", "") ?: ""
        val key = prefs.getString("sync_key", "") ?: ""
        if (url.isEmpty() || key.isEmpty()) {
            if (manual) toast("Add the sync link and key in CHANGE SETUP")
            return
        }
        val started = Sync.start(db, url, key) {
            handler.post {
                if (isDestroyed) return@post
                // Update labels only, so a half-typed form is never rebuilt.
                if (screen == "form" && editingId == null) title = formTitle()
                syncLabel?.text = Sync.status
                if (manual) toast(Sync.status)
                if (manual && screen == "list") showList()
            }
        }
        if (manual && !started) toast("Sync is already running")
        syncLabel?.text = Sync.status
    }

    private fun showList() {
        screen = "list"
        editingId = null
        title = "Saved leads: ${db.count()}"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        root.button("+ NEW LEAD") { showForm(null) }
        root.button("EXPORT ALL TO CSV") { startExport() }
        root.button("SYNC NOW") { syncNow(true) }
        syncLabel = root.label(Sync.status)
        val search = root.field("Search name, company, phone, email", InputType.TYPE_CLASS_TEXT)
        root.label("Shows up to 200 matches, newest first. Tap to edit.")
        val list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        var rows = listOf<Map<String, String>>()
        fun refresh() {
            rows = db.search(search.text.toString())
            val items = rows.map { "${it["name"]}  ·  ${it["priority"]}  ·  ${it["sync_status"]}\n${it["company"]}  ${it["phone"]}  ${it["email"]}" }
            list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { refresh() }
            override fun afterTextChanged(s: Editable?) {}
        })
        list.setOnItemClickListener { _, _, i, _ -> db.get(rows[i].getValue("id"))?.let { showForm(it) } }
        refresh()
        root.isFocusableInTouchMode = true
        setContentView(root)
        root.requestFocus()
        root.setBackgroundColor(Color.WHITE)
    }

    // ---------- card scanning ----------

    /** Uses the phone's own camera app. */
    private fun openCamera() {
        if (scanning) { toast("Still reading the card"); return }
        captureFile.delete()
        val uri = FileProvider.getUriForFile(this, "$packageName.files", captureFile)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            clipData = android.content.ClipData.newRawUri("card", uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        saveDraft()
        // Remember which lead this photo is for, in case Android closes the app behind the camera.
        prefs.edit().putString("capture_for", newLeadId()).commit()
        try {
            startActivityForResult(intent, CAMERA_REQUEST)
        } catch (e: android.content.ActivityNotFoundException) {
            toast("No camera app found. Type the details.")
        }
    }

    private fun onPhotoTaken() {
        val id = prefs.getString("capture_for", null) ?: return
        if (id != newLeadId() || !captureFile.exists() || captureFile.length() == 0L) {
            toast("No photo received. Try again or type the details.")
            return
        }
        scanning = true
        toast("Reading card...")
        thread {
            val error = try {
                CardReader.shrink(captureFile, photoOf(id)); null
            } catch (e: Exception) {
                e.message ?: "unknown error"
            } catch (e: OutOfMemoryError) {
                "not enough memory"
            }
            captureFile.delete()
            handler.post {
                scanning = false
                if (isDestroyed) return@post
                if (error != null) toast("Photo problem: $error. Type the details.")
                else {
                    clearAutoFilled()
                    scanPhoto(id)
                }
            }
        }
    }

    /** Removes values from an earlier scan, but never anything staff typed or changed. */
    private fun clearAutoFilled() {
        if (screen != "form" || editingId != null) return
        for ((key, value) in autoFilled) {
            val box = inputs[key] ?: continue
            if (box.text.toString() == value) box.setText("")
        }
        autoFilled.clear()
        cardText = ""
    }

    private fun formIsFor(id: String) = screen == "form" && editingId == null && id == newLeadId()

    private fun note(text: String) {
        scanNote = text
        scanLabel?.text = text
    }

    /** Fills empty boxes only, so anything staff typed is kept. */
    private fun fill(values: Map<String, String>): Int {
        var filled = 0
        for ((key, value) in values) {
            val box = inputs[key] ?: continue
            if (value.isNotEmpty() && box.text.isBlank()) {
                box.setText(value); autoFilled[key] = box.text.toString(); filled++
            }
        }
        saveDraft()
        return filled
    }

    private fun showOffline(lines: List<CardLine>, reason: String) {
        cardText = lines.joinToString("\n") { it.text }
        val filled = fill(CardParser.parse(lines))
        val result = if (lines.isEmpty()) "No text found. Retake the photo or type the details."
        else "Filled $filled fields. CHECK every detail before saving."
        note("OFFLINE result$reason. $result")
        toast(scanNote)
    }

    /** The offline reader. Also used for the Hindi button. */
    private fun readCard(id: String, hindi: Boolean, reason: String = "") {
        if (scanning) { toast("Still reading the card"); return }
        if (!photoOf(id).exists()) { toast("Scan a card first"); return }
        scanning = true
        if (hindi) clearAutoFilled()
        CardReader.read(photoOf(id), hindi, { lines ->
            scanning = false
            // Ignore a late result if staff have moved on to another lead or screen.
            if (isDestroyed || !formIsFor(id)) return@read
            showOffline(lines, reason)
        }, { e ->
            scanning = false
            if (!isDestroyed) note("Could not read the card: ${e.message}. Type the details.")
        })
    }

    private fun hasNetwork(): Boolean {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        @Suppress("DEPRECATION")
        return manager.activeNetworkInfo?.isConnected == true
    }

    /** Chooses online AI or offline reading for a new photo. */
    private fun scanPhoto(id: String) {
        if (!formIsFor(id)) return
        val url = prefs.getString("sync_url", "") ?: ""
        val key = prefs.getString("sync_key", "") ?: ""
        when {
            prefs.getString("scan_mode", "online") == "offline" -> readCard(id, false)
            url.isEmpty() || key.isEmpty() -> readCard(id, false, " (add the link and key in CHANGE SETUP for AI)")
            !hasNetwork() -> readCard(id, false, " (no internet)")
            else -> startOnline(id, url, key)
        }
    }

    private fun startOnline(id: String, url: String, key: String) {
        val scan = OnlineScan(id)
        online = scan
        scanning = true
        skipButton?.visibility = View.VISIBLE
        note("Reading with Online AI... (up to ${AI_LIMIT_MS / 1000} seconds)")
        val timeout = Runnable { settle(scan, scan.chooser.timeUp()) }
        scan.timeout = timeout
        handler.postDelayed(timeout, AI_LIMIT_MS.toLong())
        // The offline reader runs at the same time, so the backup is ready without extra waiting.
        CardReader.read(photoOf(id), false,
            { lines -> settle(scan, scan.chooser.offline(lines)) },
            { _ -> settle(scan, scan.chooser.offline(emptyList())) })
        val photo = photoOf(id)
        thread {
            var card: Map<String, String>? = null
            var problem = ""
            try {
                card = AiReader.read(photo, url, key, AI_LIMIT_MS)
            } catch (e: AiException) {
                problem = e.message ?: "AI failed"
            } catch (e: java.io.IOException) {
                val detail = e.message ?: ""
                problem = if (detail.startsWith("Server returned")) "Google script problem: $detail"
                else "network failed or too weak"
            } catch (e: Exception) {
                problem = "AI failed"
            } catch (e: OutOfMemoryError) {
                problem = "not enough memory"
            }
            handler.post {
                val result = card
                settle(scan, if (result != null) scan.chooser.ai(result) else scan.chooser.aiFailed(problem))
            }
        }
    }

    private fun skipOnline() {
        val scan = online ?: return
        note("Switching to the offline result...")
        settle(scan, scan.chooser.skip())
    }

    private fun cancelOnline() {
        val scan = online ?: return
        scan.timeout?.let { handler.removeCallbacks(it) }
        online = null
        scanning = false
    }

    /** Applies the chosen result once. Late replies are ignored. */
    private fun settle(scan: OnlineScan, choice: ScanChoice?) {
        if (choice == null || online !== scan || isDestroyed) return
        cancelOnline()
        skipButton?.visibility = View.GONE
        if (!formIsFor(scan.id)) { note("The scan was interrupted. Tap SCAN CARD again."); return }
        when (choice) {
            is ScanChoice.UseAi -> {
                cardText = choice.offline.joinToString("\n") { it.text }
                val card = HashMap(choice.card)
                val others = card.remove("other_phones") ?: ""
                if (others.isNotEmpty()) card["remarks"] = "Other phone(s): $others"
                val filled = fill(card)
                val doubts = ScanCheck.doubts(choice.card, choice.offline)
                val seconds = (System.currentTimeMillis() - scan.started) / 1000
                var text = "ONLINE AI result in ${seconds}s. Filled $filled fields. CHECK every detail before saving."
                if (doubts.isNotEmpty()) {
                    text += "\n⚠ Compare ${doubts.joinToString(" and ")} with the card carefully: " +
                        "the offline reader did not confirm it."
                }
                note(text)
                toast(text)
            }
            is ScanChoice.UseOffline -> showOffline(choice.lines, " (${choice.reason})")
        }
    }

    private fun showCard(id: String) {
        val file = photoOf(id)
        if (!file.exists()) { toast("No card photo for this lead"); return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), 0) }
        val image = ImageView(this).apply {
            adjustViewBounds = true
            setImageBitmap(android.graphics.BitmapFactory.decodeFile(file.path))
        }
        box.addView(image)
        val text = TextView(this).apply {
            setTextIsSelectable(true); textSize = 15f
            this.text = if (editingId == null) cardText else ""
        }
        box.addView(text)
        AlertDialog.Builder(this).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Close", null).show()
    }

    // ---------- CSV export (user chooses where the file goes) ----------

    private fun startExport() {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val who = (prefs.getString("staff", "") ?: "").replace(Regex("[^A-Za-z0-9]+"), "-")
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_TITLE, "leads-$who-$stamp.csv")
        }
        startActivityForResult(i, EXPORT_REQUEST)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CAMERA_REQUEST) {
            if (resultCode == RESULT_OK) onPhotoTaken()
            return
        }
        if (requestCode != EXPORT_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val stream = contentResolver.openOutputStream(uri) ?: throw java.io.IOException("Cannot open file")
            var n = 0
            stream.bufferedWriter(Charsets.UTF_8).use { w ->
                w.write("﻿") // lets Excel show Hindi text correctly
                w.write(Logic.csvRow(COLUMNS))
                n = db.forEach { lead -> w.write(Logic.csvRow(COLUMNS.map { lead[it] ?: "" })) }
            }
            toast("Exported $n leads. Open the file to check it.")
        } catch (e: Exception) {
            toast("EXPORT FAILED: ${e.message}")
        }
    }
}
