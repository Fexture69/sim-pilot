package dev.simpilot

import java.io.File
import java.security.MessageDigest

internal data class BackendResolution(
    val id: String,
    val transactions: Map<String, Int>,
    val runtimeTransactions: Map<String, Int>,
    val primaryDevice: Boolean,
)

internal object SwitchBackendResolver {
    val roles =
        mapOf(
            "data" to "setDefaultDataSubId",
            "voice" to "setDefaultVoiceSubId",
            "sms" to "setDefaultSmsSubId",
        )

    // Verified against ISub$Stub and ISub$Stub$Proxy in SM-S926B S926BXXSJEZK1 framework.jar
    // (Android 17 / API 37, One UI 9.0, s5e9945). Matches the SM-S948Q table.
    private val primaryFallback =
        mapOf(
            "data" to 31,
            "voice" to 34,
            "sms" to 37,
        )

    internal const val EZK1_MODEL = "SM-S926B"
    internal const val EZK1_SDK = 37
    internal const val EZK1_INCREMENTAL = "S926BXXSJEZK1"
    internal const val EZK1_FRAMEWORK_SHA256 =
        "c03f83c2018ccf600883abb159fb4e2129322ad925165b02171d276b35abb5f5"

    private val parcelHeader = Regex("""Parcel\(([0-9a-fA-F]{8})\b""")

    fun isEzk1(manufacturer: String, model: String, sdk: Int, incremental: String): Boolean =
        manufacturer.equals("samsung", ignoreCase = true) &&
            model.equals(EZK1_MODEL, ignoreCase = true) &&
            sdk == EZK1_SDK &&
            incremental == EZK1_INCREMENTAL

    fun matchesEzk1Framework(file: File): Boolean = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) } == EZK1_FRAMEWORK_SHA256
    }
        .getOrDefault(false)

    /**
     * Samsung EZK1 SubscriptionManagerService.setDefault*SubId silently drops 0 and
     * DEFAULT_SUBSCRIPTION_ID (Int.MAX_VALUE), while allowing -1 (e.g., ask always for voice) and
     * positive subscription IDs.
     */
    fun isValidTargetSubId(subId: Int): Boolean =
        subId == -1 || (subId > 0 && subId != Int.MAX_VALUE)

    /**
     * Verifies that `/system/bin/service call isub ...` returned a void Binder reply parcel with
     * writeNoException() status (0x00000000) and no exception payload.
     */
    fun isSuccessfulVoidParcel(switchResult: String): Boolean {
        if (!switchResult.startsWith("OK:")) return false
        if (!switchResult.contains("Parcel(")) return false
        if (switchResult.contains("Exception", ignoreCase = true)) return false
        val header = parcelHeader.find(switchResult)?.groupValues?.get(1) ?: return false
        return header == "00000000"
    }

    fun resolveEzk1(runtime: Map<String, Int>, frameworkMatches: () -> Boolean): BackendResolution {
        // Never mix conflicting live metadata with fixed firmware codes.
        if (runtime.any { (role, code) -> primaryFallback[role] != code }) {
            return resolve(
                primaryDevice = false,
                runtime = runtime.filter { (role, code) -> primaryFallback[role] == code },
            )
        }
        if (runtime.size == roles.size) {
            return BackendResolution(
                id = "samsung_sm_s926b_ezk1_runtime",
                transactions = runtime,
                runtimeTransactions = runtime,
                primaryDevice = true,
            )
        }
        if (!frameworkMatches()) return resolve(primaryDevice = false, runtime = runtime)
        return BackendResolution(
            id = "samsung_sm_s926b_ezk1_fallback",
            transactions = primaryFallback,
            runtimeTransactions = runtime,
            primaryDevice = true,
        )
    }

    fun resolve(primaryDevice: Boolean, runtime: Map<String, Int>): BackendResolution {
        if (!primaryDevice) {
            return if (runtime.isEmpty()) {
                BackendResolution("unsupported", emptyMap(), emptyMap(), false)
            } else {
                BackendResolution("runtime_isub", runtime, runtime, false)
            }
        }
        return when {
            runtime.size == roles.size ->
                BackendResolution(
                    "samsung_sm_s948q_dynamic_verified",
                    runtime,
                    runtime,
                    true,
                )
            runtime.isNotEmpty() ->
                BackendResolution(
                    "samsung_sm_s948q_dynamic_hybrid",
                    primaryFallback + runtime,
                    runtime,
                    true,
                )
            else ->
                BackendResolution(
                    "samsung_sm_s948q_oneui85_fallback",
                    primaryFallback,
                    emptyMap(),
                    true,
                )
        }
    }
}
