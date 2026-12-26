# Google Sheets Sync (private setup)

The Android fork exports only new, parsed bank withdrawals occurring from the app's first install time, in Toman (rial / 10). It sends Persian day/month in Asia/Tehran, the positive amount and an opaque keyed transaction identifier. All other columns stay manual. Never put your spreadsheet ID, deployment URL or token in GitHub.

1. Open your own spreadsheet. It must have a tab named `جزئیات هزینه ها` with these exact A:F headers: تاریخ، ماه، مقدار، دسته بندی، زیر دسته بندی، توضیحات. The report pivot tables are not modified.
2. Extensions → Apps Script. Paste Code.gs into the editor. Add the advanced Google Sheets service (Services → + → Google Sheets API).
3. In Project settings → Script properties, add `SPREADSHEET_ID` (the ID between /d/ and /edit) and `SYNC_TOKEN` (generate a unique random 32+ character token, e.g. `openssl rand -hex 32`). Keep these private.
4. Deploy → New deployment → Web app. Execute as **Me**; access **Anyone** so the phone can reach it without interactive Google sign-in. This makes the endpoint reachable publicly, but all writes require the private token; don't share it. Google Workspace may prohibit this mode. Authorize only your own script. Copy the HTTPS /exec URL.
5. Install Balance Sheets, grant SMS access, then Data → Google Sheets sync. Enter the deployment URL and token, Save and sync. No historical transactions before app installation are exported. Disable at any time using this dialog. Android may defer background jobs; opening the app triggers a network-constrained job. Status OK means the last job completed; Retry pending means it will retry.
6. Test with a separate copy of the workbook and a new test transaction first; never put fake transactions into a live expense tracker.

The amount cell note contains an opaque sync ID used for retry-safe duplicate detection; keep that note intact. Matching amount/date alone would incorrectly remove legitimate repeated purchases. No raw SMS, account, merchant, balance, deposit or bank name leaves the app. Internal transfers and refunds cannot reliably be inferred from withdrawal messages alone. The fixed Persian month-name schema does not distinguish years; archive or otherwise separate years yourself. Reinstall resets the install cutoff and local sync state. The original Balance stays installed separately; backups and keys are isolated by package ID. No secrets are committed.

Security: use a strong unique token; rotate via Script Properties and the app if exposed. Disable or delete the deployment if no longer needed. This is a private integration, not the upstream offline-only app.
