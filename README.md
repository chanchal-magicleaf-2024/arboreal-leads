# arboreal-leads

Offline event lead capture for Arboreal: manual entry, business card scanning (English, and Hindi on request),
CSV export and Google Sheets sync (`sync/Code.gs`).

GitHub Actions builds a **test** APK on each push (artifact `ArborealLeads-scan-test`). It is debug-signed with a
temporary key, so a later test build may not install over it. A permanent signing key, kept in GitHub Secrets,
is needed before real use. Never commit keystores or the sync key.

Card photos stay on the phone: they are not synced or included in the CSV.
