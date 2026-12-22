# Zayt w Mouneh Android release preparation

## Architecture and scope
The app is a native Android storefront using the existing website catalogue, Supabase API and customer accounts. Package: com.zaytwmouneh.app (confirm before first Play upload; package identity is permanent). Debug builds use .debug and are not production releases. Target API 36, min SDK 24. No new payment SDK, subscription or hosting.

## Build and signing
Run the Android preview GitHub Actions workflow or use Java 17, Gradle 8.13, Android SDK 36 and Pillow 11.3.0 locally:
- python android/prepare_assets.py
- node tests/android-pwa-regression.cjs
- cd android
- gradle :app:assembleDebug :app:bundleRelease

The workflow produces a debug APK, unsigned release AAB and a 512px brand icon from the existing favicon. It does not publish or sign with release credentials. The native app does not require a trusted web activity. Verify external links and Android App Links where configured; do not publish a debug fingerprint. Confirm icon cropping visually and test on a real device.

Use an existing upload key if enrolled, or create and securely retain one outside Git. Enroll in Play App Signing, sign the release bundle locally or via protected CI secrets. Configure the Google OAuth Web client ID (GOOGLE_WEB_CLIENT_ID) and Android client with the production package and appropriate signing certificate; confirm matched Supabase provider configuration. Where Android App Links are configured, verify the Play app signing SHA-256 certificate in the public assetlinks.json. Validate the package and signing certificate on a signed build. Do not upload keys or passwords to this repository.

## Listing draft
Name: Zayt w Mouneh
Short description: Authentic Lebanese mouneh, olive oil, zaatar, honey and more.
Full description:
Discover authentic Lebanese pantry essentials with Zayt w Mouneh. Browse olive oil, zaatar, honey, olives, pickles, spices and seasonal gifts. Shop in English, Arabic or French, choose delivery within Lebanon, or request an international shipping quote. Sign in to view your orders, manage your profile and collect Mouneh Points according to program rules.
Shipping availability and costs depend on destination. International requests are quotations, not confirmed orders. No new features are promised by this listing.

Prepare actual app screenshots (phone home, shop, product, cart, checkout and account) after verified Android install; 512x512 icon and 1024x500 feature graphic need final visual approval. Support: +961 81 581 230; privacy: https://zaytwmouneh.com/privacy; deletion: https://zaytwmouneh.com/account-deletion. Do not submit until links work publicly.

## Data safety draft (not final declarations)
Review each actual data flow and third-party processor against Google's definitions before submitting:
- Personal information: name, email, phone, delivery/saved addresses, account identifiers; optional birthday, referral information; gift recipient data and support/quote messages.
- Purchase history and account/rewards data: orders, transactions, status, redemption history, shipping quote items.
- App activity: product views, searches, cart events, browser/session/visitor identifiers; review Cloudflare and Supabase logs, third-party analytics configuration and actual retention.
- Photos/files or payment information: inspect actual payment proofs, upload flows and payment providers before declaring; do not assume card details are stored. No native ad SDK identified in Gradle dependencies; check all actual app and website data flows.
- Encryption in transit: HTTPS website and services; verify every endpoint. Review sharing and deletion exemptions rather than automatically claiming no sharing.
- Privacy policy, data deletion and support must be accurate for the app and website. Account-deletion page provides a direct WhatsApp request and phone fallback in all three languages. Native account settings include an authenticated deletion flow; the public account-deletion page also offers a request pathway without app access. Test both with a disposable account and verify associated-data deletion.

## Owner deletion procedure (must operationalize before publication)
1. Receive the request and verify control of the relevant account using a secure existing channel. Never request a password or verification code. Record consent and only collect necessary information.
2. Check pending orders, payments, shipping requests and applicable retention obligations; explain necessary retention and rewards consequences without unnecessary obstacles.
3. Identify all associated data across auth, membership, rewards, wallet/referrals, addresses, notifications, orders, international requests, support and analytics. Confirm foreign key relationships and retention requirements. Use a reviewed least-privilege deletion/anonymization procedure; revoke sessions and delete associated personal data that is not required to be retained. Keep legitimate financial or fraud records only as necessary; unlink/anonymize where feasible.
4. Check backup/processor retention and ensure restoration does not reactivate deleted accounts. Confirm completion to the customer. Do not rely on removing only the auth user or freezing the account.
No actual deletion was performed in this preparation.

## Release gates
- Verify production deploy and installability from Android Chrome; EN/AR/FR, physical devices, back navigation, home, account, slow network/offline retry, Google OAuth/callback, cart quantity persistence, local checkout, international request receipt, excluded destinations, payment, notifications, rewards, admin updates. Test duplicate submission protection without real orders.
- Full regression suite and current performance measurements; resolve existing mobile test failures and old deployment issues rather than disabling tests.
- Verify PWA icon rendering, notification worker lifecycle, actual Android build, launch, Play signing and Digital Asset Links, privacy/security and data safety. No Play Billing for physical goods; re-check policy before upload.
- Confirm developer identity and verification (D-U-N-S if applicable to organization), account approval, listing assets and required Play Console declarations, test track and review. For eligible new personal accounts, meet Google's 12-testers/14-days rule. This branch does not deploy or publish.
