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
const aiCalls = []; let aiStatus = 200, aiContent = JSON.stringify({ name: ' Test ', phone: '9876543210', extra: 'x' });
const props = { SYNC_KEY: 'k123' };
ctx.PropertiesService = { getScriptProperties: () => ({ getProperty: n => props[n] || null }) };
ctx.UrlFetchApp = { fetch: (url, o) => { aiCalls.push({ url, o }); return {
  getResponseCode: () => aiStatus,
  getContentText: () => JSON.stringify({ choices: [{ message: { content: aiContent } }] }) }; } };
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
const scan = (image, key = 'k123') => ctx.doPost({ postData: { contents: JSON.stringify({ key, action: 'scan', image }) } });
assert.strictEqual(scan('QUJD', 'wrong').error, 'unauthorised');
assert.strictEqual(scan('QUJD').error, 'ai_not_configured');
assert.strictEqual(aiCalls.length, 0);
props.OPENROUTER_API_KEY = 'secret-test';
assert.strictEqual(scan('not base64!').error, 'bad_image');
assert.strictEqual(scan('A'.repeat(2000001)).error, 'bad_image');
locked = true;                                           // a busy sheet must not block scanning
const ok = scan('QUJD'); locked = false;
assert.strictEqual(ok.card.name, 'Test'); assert.strictEqual(ok.card.email, ''); assert(!('extra' in ok.card));
const sent = JSON.parse(aiCalls[0].o.payload);
assert.strictEqual(sent.provider.data_collection, 'deny');
assert.strictEqual(sent.messages[0].content[1].image_url.url, 'data:image/jpeg;base64,QUJD');
assert(!JSON.stringify(ok).includes('secret-test'));
aiContent = '```json\n{"name":"Fenced"}\n```'; assert.strictEqual(scan('QUJD').card.name, 'Fenced');
aiContent = 'sorry'; assert.strictEqual(scan('QUJD').error, 'ai_bad_reply');
aiStatus = 402; assert.strictEqual(scan('QUJD').error, 'ai_http_402');
aiStatus = 200; props.NVIDIA_API_KEY = 'nv-test'; aiCalls.length = 0;
aiContent = 'Here is the result: {"name":"Nv Person","email":"n@x.example"} Done.';
const nv = scan('QUJD');
assert.strictEqual(nv.service, 'NVIDIA'); assert.strictEqual(nv.card.name, 'Nv Person');
assert.strictEqual(aiCalls.length, 1);                   // NVIDIA is primary; OpenRouter is not called
assert(aiCalls[0].url.startsWith('https://integrate.api.nvidia.com/'));
const nvSent = JSON.parse(aiCalls[0].o.payload);
assert.strictEqual(nvSent.model, 'nvidia/nemotron-3.5-super-vl-120b-a12b');
assert.strictEqual(aiCalls[0].o.headers.Authorization, 'Bearer nv-test');
assert(!('provider' in nvSent)); assert(!JSON.stringify(nv).includes('nv-test'));
aiContent = '{}'; assert.strictEqual(scan('QUJD').error, 'ai_bad_reply');
aiStatus = 429; assert.strictEqual(scan('QUJD').error, 'ai_http_429');
ctx.UrlFetchApp.fetch = () => { throw new Error('network'); };
assert.strictEqual(scan('QUJD').error, 'ai_failed');
console.log('All script checks passed');
