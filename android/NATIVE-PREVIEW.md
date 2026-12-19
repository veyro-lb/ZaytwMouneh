# Standalone Android native-shell preview 1.1.0

This branch replaces the crashing Trusted Web Activity launcher with a native Android Activity hosting the owned HTTPS storefront. It deliberately uses the platform SDK rather than exposing a Capacitor plugin bridge to a remotely loaded page. This is a hybrid app, not a fully native rebuild. The website, checkout, inventory, customer data and Supabase are not edited.

Implemented: Android branded splash/theme, independent WebView process, native back, navigation menu, language menu, Android share sheet for public product/store URLs, haptic feedback, safe-area/keyboard handling, persistent first-party website storage, explicit HTTPS/external routing, document picker, failure/retry screen and recovery from WebView renderer termination. No automatic submission/replay, no native JS bridge, file access disabled, TLS enforced.

Not implemented: native FCM push, Google OAuth app session handoff, biometric authentication, verified links, release signing, storefront UI adaptation beyond existing web design. Google OAuth is deliberately not run in embedded WebView; secure browser/PKCE return flow is required before publication. External browser sessions do not automatically synchronize with in-app sessions. WebView does not replace native push delivery. User should test email login, file picker, cart, checkout (without real orders), links and language behavior. Do not publish until these gates are verified.

Debug builds have the existing .debug application ID, but ephemeral CI debug keys can differ from previous APK. Uninstall the old developer preview if installation conflicts; this removes app-local data, not server account history. Configure a securely stored stable signing key before repeatable distribution.

Build with existing Android preview action. No backend changes or new paid services. This branch targets the previous Android preparation branch, not production main.