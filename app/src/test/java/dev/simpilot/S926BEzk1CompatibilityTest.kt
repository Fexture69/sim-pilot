package dev.simpilot

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class S926BEzk1CompatibilityTest {
    private val expected = mapOf("data" to 31, "voice" to 34, "sms" to 37)
    private val physical = SimLine(3, 0, "Jio 4G", "JIO")
    private val esim = SimLine(7, 1, "Airtel", "Airtel", embedded = true)

    @Test
    fun ezk1MatchRequiresExactDeviceAndFirmware() {
        fun matches(
            manufacturer: String = "samsung",
            model: String = "SM-S926B",
            sdk: Int = 37,
            incremental: String = "S926BXXSJEZK1",
        ): Boolean = SwitchBackendResolver.isEzk1(manufacturer, model, sdk, incremental)

        assertTrue(matches())
        assertTrue(matches(manufacturer = "Samsung", model = "sm-s926b"))
        assertFalse(matches(manufacturer = "Google"))
        assertFalse(matches(model = "SM-S926U"))
        assertFalse(matches(model = "SM-S948Q"))
        assertFalse(matches(sdk = 36))
        assertFalse(matches(incremental = "S926BXXUIEZJB"))
        assertFalse(matches(incremental = "S926BXXSJEZK1-mod"))
    }

    @Test
    fun completeRuntimeDiscoverySkipsFrameworkRead() {
        val result =
            SwitchBackendResolver.resolveEzk1(expected) {
                error("Framework hash should not be computed when runtime discovery is complete")
            }

        assertEquals("samsung_sm_s926b_ezk1_runtime", result.id)
        assertEquals(expected, result.transactions)
        assertEquals(expected, result.runtimeTransactions)
        assertTrue(result.primaryDevice)
    }

    @Test
    fun incompleteRuntimeMetadataRequiresVerifiedEzk1Framework() {
        for (partial in
            listOf(emptyMap(), mapOf("data" to 31), mapOf("data" to 31, "voice" to 34))) {
            val verified = SwitchBackendResolver.resolveEzk1(partial) { true }
            assertEquals("samsung_sm_s926b_ezk1_fallback", verified.id)
            assertEquals(expected, verified.transactions)
            assertEquals(partial, verified.runtimeTransactions)
            assertTrue(verified.primaryDevice)

            val unverified = SwitchBackendResolver.resolveEzk1(partial) { false }
            assertEquals(partial, unverified.transactions)
            assertFalse(unverified.primaryDevice)
            assertEquals(
                if (partial.isEmpty()) "unsupported" else "runtime_isub",
                unverified.id,
            )
        }
    }

    @Test
    fun conflictingRuntimeCodesNeverActivateHardcodedFallback() {
        val mixed =
            SwitchBackendResolver.resolveEzk1(mapOf("data" to 31, "sms" to 99)) {
                error("Fallback must never run on conflicting runtime metadata")
            }
        assertEquals("runtime_isub", mixed.id)
        assertEquals(mapOf("data" to 31), mixed.transactions)
        assertFalse(mixed.primaryDevice)

        val allConflicting = SwitchBackendResolver.resolveEzk1(mapOf("data" to 34)) { true }
        assertEquals("unsupported", allConflicting.id)
        assertTrue(allConflicting.transactions.isEmpty())
    }

    @Test
    fun frameworkHashRejectsWrongOrMissingFilesAndAcceptsStockEzk1() {
        val temp = File.createTempFile("framework-ezk1-test", ".jar")
        try {
            temp.writeText("not stock EZK1 framework")
            assertFalse(SwitchBackendResolver.matchesEzk1Framework(temp))
        } finally {
            temp.delete()
        }
        assertFalse(SwitchBackendResolver.matchesEzk1Framework(temp))

        System.getenv("SIM_PILOT_EZK1_FRAMEWORK")?.let { path ->
            assertTrue(SwitchBackendResolver.matchesEzk1Framework(File(path)))
        }
    }

    @Test
    fun targetSubscriptionValidationMatchesEzk1SubscriptionManagerService() {
        assertTrue(SwitchBackendResolver.isValidTargetSubId(-1))
        assertTrue(SwitchBackendResolver.isValidTargetSubId(1))
        assertTrue(SwitchBackendResolver.isValidTargetSubId(2))
        assertFalse(SwitchBackendResolver.isValidTargetSubId(-2))
        assertFalse(SwitchBackendResolver.isValidTargetSubId(0))
        assertFalse(SwitchBackendResolver.isValidTargetSubId(Int.MAX_VALUE))
    }

    @Test
    fun voidParcelValidationDistinguishesSuccessFromBinderException() {
        assertTrue(
            SwitchBackendResolver.isSuccessfulVoidParcel(
                "OK:Result: Parcel(00000000    '....')",
            ),
        )
        assertFalse(
            SwitchBackendResolver.isSuccessfulVoidParcel(
                "OK:Result: Parcel(fffffff7 ffffffff 00000010 'SecurityException')",
            ),
        )
        assertFalse(
            SwitchBackendResolver.isSuccessfulVoidParcel(
                "OK:Result: Parcel(ffffffff    '....')",
            ),
        )
        assertFalse(SwitchBackendResolver.isSuccessfulVoidParcel("ERROR:Command failed: 1"))
    }

    @Test
    fun simSelectionLabelsAndProfileGuardsHandlePhysicalAndEsimLines() {
        assertEquals("SIM 1 · Jio 4G", physical.selectionLabel)
        assertEquals("eSIM 2 · Airtel", esim.selectionLabel)
        assertEquals("SIM 1", SimLine(1, 0, "SIM 1", "JIO").selectionLabel)
        assertTrue(esim.matchesActiveProfile(7, 1, true))
        assertFalse(esim.matchesActiveProfile(8, 1, true))
        assertFalse(esim.matchesActiveProfile(7, 0, true))
        assertFalse(esim.matchesActiveProfile(7, 1, false))
        assertFalse(esim.copy(slotIndex = -1).matchesActiveProfile(7, -1, true))

        assertTrue(AutoSwitchDecider.canUseAlternate(esim))
        assertFalse(AutoSwitchDecider.canUseAlternate(esim.copy(opportunistic = true)))
    }

    @Test
    fun temporaryDataRoutePausesOnlyWhenBothDefaultAndActiveDiffer() {
        assertTrue(hasTemporaryDataRoute(defaultDataSubId = 1, activeDataSubId = 2))
        assertTrue(hasTemporaryDataRoute(defaultDataSubId = 2, activeDataSubId = 1))
        assertFalse(hasTemporaryDataRoute(defaultDataSubId = 2, activeDataSubId = 2))
        assertFalse(hasTemporaryDataRoute(defaultDataSubId = 2, activeDataSubId = -1))
        assertFalse(hasTemporaryDataRoute(defaultDataSubId = -1, activeDataSubId = 2))
    }

    @Test
    fun displayTechnologyPreserves5gModemOverrideOverLteAnchor() {
        assertEquals(
            "5G NSA",
            SignalStrengthRadioFallback.displayTechnology("4G", "5G NSA", null),
        )
        assertEquals("5G+", SignalStrengthRadioFallback.displayTechnology("4G+", "5G+", null))
        assertEquals("5G SA", SignalStrengthRadioFallback.displayTechnology("5G SA", "5G", null))
        assertEquals("5G NSA", SignalStrengthRadioFallback.displayTechnology("5G NSA", "5G+", null))
        assertEquals("4G+", SignalStrengthRadioFallback.displayTechnology("4G", "4G+", null))
        assertEquals("4G", SignalStrengthRadioFallback.displayTechnology("4G", "—", null))
        assertEquals("5G NSA", SignalStrengthRadioFallback.displayTechnology(null, "—", "5G NSA"))
    }
}
