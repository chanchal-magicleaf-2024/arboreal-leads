/**
 * Arboreal event leads: receives batches from the phones and writes them to a Google Sheet.
 * Setup: paste into the Sheet's Apps Script editor, add the Script Property SYNC_KEY
 * (a long random text), then deploy as a Web app.
 */
const SHEET_NAME = 'Leads';
const MAX_BATCH = 50;
const FIELDS = ['id', 'created_at', 'updated_at', 'event', 'staff', 'name', 'company',
  'designation', 'phone', 'email', 'visitor_type', 'interests', 'priority', 'next_steps',
  'consent', 'consent_text', 'consent_at', 'remarks'];
const HEADERS = FIELDS.concat(['received_at', 'possible_duplicate_of']);

function doPost(e) {
  let body;
  try {
    body = JSON.parse(e.postData.contents);
  } catch (err) {
    return reply({ ok: false, error: 'bad_request' });
  }
  const key = PropertiesService.getScriptProperties().getProperty('SYNC_KEY');
  if (!key || !body || body.key !== key) return reply({ ok: false, error: 'unauthorised' });
  if (!Array.isArray(body.leads) || body.leads.length > MAX_BATCH) {
    return reply({ ok: false, error: 'bad_batch' });
  }
  // Only one phone writes at a time. A phone that cannot get a turn retries later.
  const lock = LockService.getScriptLock();
  if (!lock.tryLock(30000)) return reply({ ok: false, error: 'busy' });
  try {
    const result = saveLeads(body.leads);
    SpreadsheetApp.flush(); // confirm only after the rows are written
    return reply({ ok: true, accepted: result.accepted, rejected: result.rejected });
  } catch (err) {
    console.error(err);
    return reply({ ok: false, error: 'write_failed' });
  } finally {
    lock.releaseLock();
  }
}

function saveLeads(leads) {
  const sheet = getSheet();
  const last = sheet.getLastRow();
  const rows = last > 1 ? sheet.getRange(2, 1, last - 1, HEADERS.length).getValues() : [];
  const col = name => HEADERS.indexOf(name);
  const byId = {}, byPhone = {}, byEmail = {};
  const remember = (row, index) => {
    const id = String(row[col('id')]);
    byId[id] = index;
    const p = phoneKey(row[col('phone')]), m = emailKey(row[col('email')]);
    if (p && !byPhone['k' + p]) byPhone['k' + p] = id;
    if (m && !byEmail['k' + m]) byEmail['k' + m] = id;
  };
  rows.forEach(remember);

  const accepted = [], rejected = [], added = [];
  leads.forEach(lead => {
    const id = lead && String(lead.id || '');
    if (!id || !/^[0-9a-fA-F-]{36}$/.test(id)) {
      rejected.push(id || '');
      return;
    }
    const values = FIELDS.map(f => String(lead[f] == null ? '' : lead[f]).slice(0, 2000));
    const index = Object.prototype.hasOwnProperty.call(byId, id) ? byId[id] : -1;
    if (index >= 0) {
      const existing = index < rows.length ? rows[index] : added[index - rows.length];
      // A retry or an older copy never overwrites a newer one.
      if (String(lead.updated_at) > String(existing[col('updated_at')])) {
        const row = values.concat([new Date().toISOString(), existing[col('possible_duplicate_of')]]);
        if (index < rows.length) {
          writeRows(sheet, index + 2, [row]);
          rows[index] = row;
        } else {
          added[index - rows.length] = row;
        }
      }
    } else {
      const p = phoneKey(lead.phone), m = emailKey(lead.email);
      const duplicate = (p && byPhone['k' + p]) || (m && byEmail['k' + m]) || '';
      const row = values.concat([new Date().toISOString(), duplicate]);
      remember(row, rows.length + added.length);
      added.push(row);
    }
    accepted.push(id);
  });
  if (added.length) writeRows(sheet, rows.length + 2, added);
  return { accepted: accepted, rejected: rejected };
}

function writeRows(sheet, startRow, rows) {
  const needed = startRow + rows.length - 1;
  if (needed > sheet.getMaxRows()) {
    sheet.insertRowsAfter(sheet.getMaxRows(), needed - sheet.getMaxRows());
  }
  const range = sheet.getRange(startRow, 1, rows.length, HEADERS.length);
  range.setNumberFormat('@'); // keep phone numbers and dates as typed
  range.setValues(rows.map(r => r.map(safeCell)));
}

/** Stops typed text from running as a spreadsheet formula. */
function safeCell(value) {
  const s = String(value);
  return /^[=+\-@']/.test(s) ? "'" + s : s;
}

function phoneKey(v) { return String(v || '').replace(/[^0-9]/g, '').slice(-10); }
function emailKey(v) { return String(v || '').trim().toLowerCase(); }

function getSheet() {
  const book = SpreadsheetApp.getActiveSpreadsheet();
  const sheet = book.getSheetByName(SHEET_NAME) || book.insertSheet(SHEET_NAME);
  if (sheet.getLastRow() === 0) {
    sheet.getRange(1, 1, 1, HEADERS.length).setValues([HEADERS]);
    sheet.setFrozenRows(1);
  }
  return sheet;
}

function reply(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
