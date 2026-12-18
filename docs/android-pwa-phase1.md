# Android PWA phase 1

Existing site-manifest.webmanifest and admin-sw.js are shared with account and notification functionality. Preserve the existing /account launch URL and identity. Homepage and shop now link the same manifest and register the shared worker only if no registration exists. Offline fallback is restricted to public browsing routes; checkout, account and API requests are not cached by the new logic. Existing admin cache behavior and push handlers are retained. Duplicate worker and manifest removed.

Release gates: reconcile with current main, verify 512px and maskable icon, test worker lifecycle and notification delivery, verify Cloudflare response headers and offline fallback, run regression suite and test Android installation and OAuth. No production deployment yet.
