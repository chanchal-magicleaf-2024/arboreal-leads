const fs = require('fs'), vm = require('vm'), assert = require('assert'), crypto = require('crypto');
// In-memory stand-in for the Google services. It does not reproduce real Sheets behaviour.
const grid = []; let maxRows = 1000, locked = false;
const sheet = {
  getLastRow: () => grid.length, getMaxRows: () => maxRows,
  insertRowsAfter: (_, n) => { maxRows += n; }, setFrozenRows() {},
  getRange: (r, c, n, w) => { assert(r + n - 1 <= maxRows); return {
    setNumberFormat() {},
    getValues: () => grid.slice(r - 1, r - 1 + n).map(x => x.slice()),
    setValues: v => v.forEach((row, i) => { grid[r - 1 + i] = row.map(s => s.startsWith("'") ? s.slice(1) : s); })
  }; }
};
const ctx = { console,
  PropertiesService: { getScriptProperties: () => ({ getProperty: () => 'k123' }) },
  LockService: { getScriptLock: () => ({ tryLock: () => !locked, releaseLock() {} }) },
  SpreadsheetApp: { flush() {}, getActiveSpreadsheet: () => ({ getSheetByName: () => sheet }) },
  ContentService: { MimeType: {}, createTextOutput: t => ({ setMimeType: () => JSON.parse(t) }) } };
vm.createContext(ctx); vm.runInContext(fs.readFileSync('Code.gs', 'utf8'), ctx);
const post = (leads, key = 'k123') => ctx.doPost({ postData: { contents: JSON.stringify({ key, leads }) } });
const lead = o => Object.assign({ id: crypto.randomUUID(), updated_at: '2026-12-15T10:00:00+0530', name: 'A', phone: '+91 98765 43210' }, o);

assert.strictEqual(post([], 'wrong').error, 'unauthorised');
assert.strictEqual(post(Array(51).fill(lead())).error, 'bad_batch');
locked = true; assert.strictEqual(post([lead()]).error, 'busy'); locked = false;
const a = lead(), b = lead({ phone: '09876543210' });
assert.strictEqual(post([a, a, b]).accepted.length, 3);
assert.strictEqual(grid.length, 3);                      // header + a + b
assert.strictEqual(grid[2][19], a.id);                   // b flagged as duplicate of a
post([a]); assert.strictEqual(grid.length, 3);           // retry adds nothing
post([{ ...a, name: 'New', updated_at: '2026-12-15T11:00:00+0530' }]);
post([a]); assert.strictEqual(grid[1][5], 'New');        // older copy ignored
assert.strictEqual(post([{ id: 'x' }]).rejected.length, 1);
for (let i = 0; i < 100; i++) post(Array.from({ length: 50 }, (_, j) => lead({ phone: String(7000000000 + i * 50 + j) })));
assert.strictEqual(grid.length, 5003);
console.log('All script checks passed');
