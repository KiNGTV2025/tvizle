# Font asset / startup measurement patch

- Seven WOFF data URIs in the served HTML are replaced with same-origin `/.umit-fonts/font-01.woff` … `font-07.woff` paths.
- Android WebView intercepts only those exact same-host paths and serves the WOFF files from `app/src/main/assets/umit-fonts/`. No `file://` access or change to SecurePage encryption/cache format is made.
- Startup timing is recorded in `onvolog.txt` as `BOOT_PERF` milestones (`page_started`, `page_response`, `first_commit_visible`, `page_finished`).
- Logcat tag `UmitBootPerf` separates cached blob read/decrypt/inflate timing.

Deployment note: publish `tv-izle-watchnext-optimized.html` through the existing page-encryption pipeline. The APK asset files must be included in the corresponding app build.
