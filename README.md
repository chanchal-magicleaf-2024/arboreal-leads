# arboreal-leads

Offline event lead capture for Arboreal: manual entry, business card scanning (English, and Hindi on request),
CSV export and Google Sheets sync (`sync/Code.gs`).

GitHub Actions builds a **test** APK on each push (artifact `ArborealLeads-scan-test`). It is debug-signed with a
temporary key, so a later test build may not install over it. A permanent signing key, kept in GitHub Secrets,
is needed before real use. Never commit keystores or the sync key.

Card photos stay on the phone: they are not synced or included in the CSV.

## Online AI scanning
Phone -> Google Apps Script (`action: scan`) -> OpenRouter. The OpenRouter key is a Script Property, never in the app.
Offline OCR runs alongside and is used if there is no network, the AI fails, takes over 12 s, or staff skip it.
Card photos sent in this mode leave the phone; provider routing is limited to `data_collection: deny`.

If the `NVIDIA_API_KEY` Script Property is set, NVIDIA is used instead of OpenRouter. NVIDIA's API Trial Terms limit
the free service to testing and evaluation (not production) and say not to upload personal information.
