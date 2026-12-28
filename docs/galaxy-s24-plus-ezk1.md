# Galaxy S24+ (SM-S926B / S926BXXSJEZK1) Port Notes

This port adapts upstream `OneUI-Mods/sim-pilot` `v1.11.12` specifically for the Samsung Galaxy S24+ (`SM-S926B`, `e2s` / Exynos 2400 `s5e9945`, CSC `INS`) running factory firmware `S926BXXSJEZK1` (`CP2A.260605.016.S926BXXSJEZK1`, Android 17 / API 37, One UI 9.0 / `ro.build.version.oneui=90000`, `ro.build.version.sem=3701`).

## Firmware-Verified Interfaces (`AP_S926BXXSJEZK1...tar.md5`)

### 1. `ISub` Binder Transactions (`framework.jar` + `telephony-common.jar`)

Verified directly against `com.android.internal.telephony.ISub$Stub`, `ISub$Stub$Proxy`, and `com.android.internal.telephony.subscription.SubscriptionManagerService` in stock `S926BXXSJEZK1`:

| Role | AIDL Method | Signature | Transaction Code | Verified Side Effects in `SubscriptionManagerService` |
| --- | --- | --- | ---: | --- |
| Data | `setDefaultDataSubId` | `(I)V` | `31` (`0x1f`) | Updates `multi_sim_data_call`, `multi_sim_data_call_slot`, `multi_sim_existing_data_call`; remaps RAF; notifies `MultiSimSettingController` & `PhoneSwitcher` callbacks; broadcasts `ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED` |
| Calls | `setDefaultVoiceSubId` | `(I)V` | `34` (`0x22`) | Updates `multi_sim_voice_call`, `multi_sim_voice_call_slot`, `multi_sim_existing_voice_call`; updates `TelecomManager.setUserSelectedOutgoingPhoneAccount`; broadcasts `ACTION_DEFAULT_VOICE_SUBSCRIPTION_CHANGED` |
| Messages | `setDefaultSmsSubId` | `(I)V` | `37` (`0x25`) | Updates `multi_sim_sms`, `multi_sim_sms_slot`, `multi_sim_existing_sms`; broadcasts `DEFAULT_SMS_SUBSCRIPTION_CHANGED` |

- `framework.jar` stock SHA-256: `c03f83c2018ccf600883abb159fb4e2129322ad925165b02171d276b35abb5f5` (54,773,772 bytes).
- `com.android.shell` (Shizuku UID 2000) is granted `MODIFY_PHONE_STATE`, `READ_PRIVILEGED_PHONE_STATE`, `PACKAGE_USAGE_STATS`, `DUMP`, and `WRITE_SECURE_SETTINGS` in `system/etc/permissions/privapp-permissions-platform.xml`.
- Runtime `ISub$Stub` discovery always takes priority (`samsung_sm_s926b_ezk1_runtime`). If runtime discovery returns an incomplete, non-conflicting map on exact `samsung / SM-S926B / API 37 / S926BXXSJEZK1`, `/system/framework/framework.jar` is SHA-256 verified once before activating `samsung_sm_s926b_ezk1_fallback`. Any conflicting live transaction code disables fallback and drops conflicting roles.
- `SubscriptionManagerService` silently ignores `subId == 0` and `subId == Int.MAX_VALUE`; `ShellUserService` rejects both before invoking Binder and checks that `service call isub` returns a zero-status void reply (`Parcel(00000000 ...)` with no exception).

### 2. One UI 9 Multi-SIM, eSIM, Radio, and Netstats Adaptations

- **Slot-mirror settings observers**: `MonitorService` observes `multi_sim_data_call_slot`, `multi_sim_voice_call_slot`, and `multi_sim_sms_slot` in addition to the subId settings keys.
- **Physical SIM / eSIM distinction and race guard**: `SimLine` tracks `embedded` (`isEmbedded`) and `opportunistic` (`isOpportunistic`). Opportunistic subscriptions are excluded from automatic failover candidates, UI selectors show `SIM N` vs `eSIM N`, and manual/auto switches verify active subscription profile identity right before sending the Binder call.
- **Temporary data route protection**: When One UI 9 `PhoneSwitcher` temporarily routes data over the non-default SIM (`activeDataSubId > 0 && activeDataSubId != defaultDataSubId`), automatic failover pauses instead of probing the wrong line or fighting Android's temporary route.
- **Exynos 2400 / One UI 9 display overrides**: `TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO` (`2`) maps to `4G+`, `NR_NSA` / `NR_NSA_MMWAVE` map to `5G NSA`, and `SignalStrengthRadioFallback.displayTechnology` preserves 5G modem overrides when NetMonster only observes the LTE anchor cell without distorting radio scoring.
- **Android 17 `dumpsys netstats --full`**: Verified against `com.google.android.tethering_compressed.apex` (`NetworkStatsService`, `NetworkIdentity.toString()`, `NetworkStatsHistory.dump()`). `NetstatsDumpParser` accepts Android 17's bracketed transport set (`transports=[0]`) alongside `type=0,` and `transports={0}`.

## Verification

### Host Verification

```sh
SIM_PILOT_EZK1_FRAMEWORK=/path/to/stock/ezk1/framework.jar ./gradlew spotlessCheck :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

### Live Device Verification (`SM-S926B` / `S926BXXSJEZK1`)

Verified on a live `SM-S926B` running `S926BXXSJEZK1` (API 37, One UI `90000`, stock `/system/framework/framework.jar` SHA-256 `c03f83c2018ccf600883abb159fb4e2129322ad925165b02171d276b35abb5f5`) via side-by-side install `dev.simpilot.ezk1` (`1.11.12-s926b-ezk1`):

- Shizuku `ShellUserService` (`dev.simpilot.ezk1:sim_shell`) bound cleanly as `shell`.
- `describeBackend()` resolved `samsung_sm_s926b_ezk1_runtime` (`primaryDevice: true`) with live runtime transactions `{"data": 31, "voice": 34, "sms": 37}` across all three roles (`data, voice, sms`).
- Home screen displayed `Switching method: Galaxy S24+ (EZK1) / ISub` and active `SIM 1` / `SIM 2` states.
