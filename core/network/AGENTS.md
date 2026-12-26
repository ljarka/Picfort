# :core:network

OkHttp, credential storage, Picfort server client and network error mapping.

## Scope
- Server client: `PicfortServerClient` (`com.github.ljarka.picfort.core.network`). For code shared with iOS it implements
  `PicfortServer` from `:core:server` (`PicfortServerClientTest`); `PicfortServerException` lives there too, same package.
- Credentials & settings: `SecurePreferencesStore` (DataStore + Keystore, auto-recovers from lost/invalidated Keystore keys, non-blocking async writes; tested in `SecurePreferencesStoreTest`, T-108), `AccessTokenStore`, `FrameSettingsStore`,
  `normalizeFrameUrl()`.
- Plain http only on the local network: `CleartextPolicyInterceptor` here; the rule and `defaultSchemeFor()` (no scheme typed:
  http:// on the local network, else https://, T-058) in `:core:server`, same package, shared with iOS.
- Qualifier: `@PicfortHttpClient`.
- Setup mistakes and their fixes (`SetupHints.kt`, T-086) moved to `:core:server`, same package, shared with iOS (T-169).

## Verification
```bash
./gradlew :core:network:build :core:network:testDebugUnitTest
```
