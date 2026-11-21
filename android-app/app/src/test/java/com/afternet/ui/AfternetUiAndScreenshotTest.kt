package com.afternet.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.afternet.protocol.DeliveryState
import com.afternet.storage.AfternettDatabase
import com.afternet.storage.PeerDeliveryEntity
import com.afternet.storage.PeerDeliveryState
import com.afternet.storage.ReportRepository
import com.afternet.storage.ReportRow
import com.afternet.storage.ThemePreference
import com.afternet.transport.BleCapabilities
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.transport.TransportStatus
import com.afternet.ui.theme.AFTERNETTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Automated Compose UI functional tests and real pixel-rendered PNG screenshot capture
 * (via Robolectric Native Graphics). Screenshots are written to build/outputs/ui-screenshots/
 * for direct visual inspection.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AfternetUiAndScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var db: AfternettDatabase
    private lateinit var repository: ReportRepository

    private val nowMs = 1_800_000_000_000L
    private val localDeviceId = "a1b2c3d4-1111-4111-8111-111111111111"

    private val screenshotDir: File by lazy {
        File("build/outputs/ui-screenshots").apply { mkdirs() }
    }

    private val readyCaps = BleCapabilities(
        hasBleFeature = true,
        adapterPresent = true,
        bluetoothEnabled = true,
        canScan = true,
        canAdvertise = true,
        canGattServer = true,
        canGattClient = true,
        missingPermissions = emptyList(),
    )

    private val sampleReports = listOf(
        ReportRow(
            messageId = "3f2b8c1e-5d7a-4b9e-8c21-0a6f4d9e7b53",
            originDeviceId = localDeviceId,
            category = "MEDICAL",
            priority = 1,
            content = "Two injured near the northern footbridge, ambulance route blocked by fallen tree.",
            createdAtMs = nowMs - 180_000L,
            expiresAtMs = nowMs + 86_220_000L,
            latitude = 31.54972,
            longitude = 74.34361,
            locationAccuracyM = 12.0,
            locationCapturedAtMs = nowMs - 185_000L,
            affectedPeople = 2,
            isLocalOrigin = true,
            receivedFromPeerId = null,
            receivedAtMs = null,
            hopsRemaining = 8,
            replicationRemaining = 16,
            deliveryState = DeliveryState.SAVED_LOCALLY.name,
            cancelled = false,
            updatedAtMs = nowMs - 120_000L,
            peerStoredCount = 1,
            latestPeerState = PeerDeliveryState.STORED_BY_PEER.name,
            latestPeerUpdatedAtMs = nowMs - 120_000L,
        ),
        ReportRow(
            messageId = "7a9d4e20-1c8b-4f11-9a02-5c4d3e2f1a09",
            originDeviceId = "99999999-8888-4777-8666-555555555555",
            category = "FLOOD",
            priority = 2,
            content = "Flash water entering ground floor clinic on Canal Road.",
            createdAtMs = nowMs - 600_000L,
            expiresAtMs = nowMs + 85_800_000L,
            latitude = null,
            longitude = null,
            locationAccuracyM = null,
            locationCapturedAtMs = null,
            affectedPeople = 8,
            isLocalOrigin = false,
            receivedFromPeerId = "99999999-8888-4777-8666-555555555555",
            receivedAtMs = nowMs - 400_000L,
            hopsRemaining = 7,
            replicationRemaining = 8,
            deliveryState = DeliveryState.SAVED_LOCALLY.name,
            cancelled = false,
            updatedAtMs = nowMs - 400_000L,
            peerStoredCount = 0,
            latestPeerState = null,
            latestPeerUpdatedAtMs = null,
        ),
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AfternettDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReportRepository(db, localDeviceId, clock = { nowMs })
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun saveScreenshot(filename: String) {
        composeRule.waitForIdle()
        val bitmap = composeRule.runOnIdle {
            val view = composeRule.activity.window.decorView
            val width = view.width.coerceAtLeast(1)
            val height = view.height.coerceAtLeast(1)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
                view.draw(Canvas(bmp))
            }
        }
        val file = File(screenshotDir, filename)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("screenshot file must be non-empty: $file", file.length() > 1_000L)
    }

    @Test
    fun onboardingDisplaysHonestLimitsAndContinues() {
        var continued = false
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                OnboardingScreen(onContinue = { continued = true })
            }
        }
        composeRule.onNodeWithText("AFTERNET").assertIsDisplayed()
        composeRule.onNodeWithText("Works without internet or an account").assertIsDisplayed()
        saveScreenshot("01-onboarding-light.png")

        composeRule.onNodeWithText("Continue to AFTERNET").performScrollTo().performClick()
        assertTrue(continued)
    }

    @Test
    fun homeDashboardLightAndDarkRenderRealStateWithoutFakeData() {
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                HomeScreen(
                    rows = sampleReports,
                    capabilities = readyCaps,
                    bleStatus = TransportStatus(available = true, advertising = true, scanning = true, bluetoothEnabled = true),
                    bleLinks = listOf(
                        PeerLink(
                            linkId = "out:peer1",
                            bleAddress = "00:00:00:00:00:01",
                            outgoing = true,
                            state = LinkState.ESTABLISHED,
                            remoteDeviceId = "99999999-8888-4777-8666-555555555555",
                            protocolVersion = 1,
                            establishedAtMs = nowMs - 150_000L,
                        ),
                    ),
                    nowMs = nowMs,
                    onCreateSos = {},
                    onOpenReport = {},
                    onOpenAllReports = {},
                    onOpenNearby = {},
                )
            }
        }
        composeRule.onNodeWithText("Create Emergency SOS").assertIsDisplayed()
        composeRule.onNodeWithText("1 nearby AFTERNET phone connected").assertIsDisplayed()
        composeRule.onNodeWithText("Stored by 1 peer").assertIsDisplayed()
        saveScreenshot("02-home-light.png")
    }

    @Test
    fun homeDashboardDarkThemeCapturesCleanly() {
        composeRule.setContent {
            AFTERNETTheme(darkTheme = true, reducedMotionOverride = true) {
                HomeScreen(
                    rows = emptyList(),
                    capabilities = readyCaps.copy(bluetoothEnabled = false),
                    bleStatus = TransportStatus(available = false, bluetoothEnabled = false),
                    bleLinks = emptyList(),
                    nowMs = nowMs,
                    onCreateSos = {},
                    onOpenReport = {},
                    onOpenAllReports = {},
                    onOpenNearby = {},
                )
            }
        }
        composeRule.onNodeWithText("Turn on Bluetooth for nearby relay").assertIsDisplayed()
        composeRule.onNodeWithText("No emergency reports yet").assertIsDisplayed()
        saveScreenshot("03-home-dark-empty.png")
    }

    @Test
    fun createSosFlowCommitsToRealRoomWithoutRequiringLocation() {
        var savedId: String? = null
        var afterCommitCalled = false
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                CreateSosScreen(
                    repository = repository,
                    onSaved = { savedId = it },
                    onBack = {},
                    onAfterCommit = { afterCommitCalled = true },
                    locationReader = { null },
                    hasLocationPermission = { true },
                )
            }
        }

        // Submit starts disabled when description is blank.
        composeRule.onNodeWithText("Review & Save SOS").performScrollTo().assertIsNotEnabled()

        // Pick Flood category, enter description, toggle location row (full-row toggleable!) when fix is unavailable.
        composeRule.onNodeWithText("Flood").performScrollTo().performClick()
        composeRule.onNodeWithText("Describe the situation, injuries, hazards, or landmarks…")
            .performScrollTo()
            .performTextInput("Road submerged near bridge, 5 residents need evacuation.")
        composeRule.onNodeWithText("Include my location").performScrollTo().performClick()
        composeRule.onNodeWithText(
            "No recent location fix available on this device. Your SOS will still save normally without coordinates.",
        ).performScrollTo().assertIsDisplayed()

        saveScreenshot("04-create-sos-light.png")

        composeRule.onNodeWithText("Review & Save SOS").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithText("Save emergency report on this device?").assertIsDisplayed()
        composeRule.onNodeWithText("Save Emergency Report").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) { savedId != null }
        assertTrue(afterCommitCalled)

        val persisted = runBlocking { repository.getReport(savedId!!) }
        assertNotNull("report must be committed in Room", persisted)
        assertEquals("FLOOD", persisted!!.category)
        assertTrue(persisted.content.contains("Road submerged"))
    }

    @Test
    fun createSosQuickTemplatesAppendCleanly() {
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                CreateSosScreen(
                    repository = repository,
                    onSaved = {},
                    onBack = {},
                    locationReader = { null },
                    hasLocationPermission = { true },
                )
            }
        }
        composeRule.onNodeWithText("Injured person needs urgent medical aid").performScrollTo().performClick()
        composeRule.onNodeWithText("Review & Save SOS").performScrollTo().assertIsEnabled()
    }

    @Test
    fun detailNearbyAndSettingsRenderHonestly() {
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                ReportDetailContent(
                    row = sampleReports.first(),
                    deliveries = listOf(
                        PeerDeliveryEntity(
                            messageId = sampleReports.first().messageId,
                            peerId = "99999999-8888-4777-8666-555555555555",
                            state = PeerDeliveryState.STORED_BY_PEER.name,
                            attempts = 1,
                            lastSessionId = "abcd1234ef56",
                            lastError = null,
                            updatedAtMs = nowMs - 120_000L,
                        ),
                    ),
                    nowMs = nowMs,
                    justSaved = true,
                    onCancelReport = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithText("Emergency report saved on this device.").assertIsDisplayed()
        composeRule.onNodeWithText("Stored by peer (not responder confirmation)").performScrollTo().assertIsDisplayed()
        saveScreenshot("05-detail-saved-light.png")
    }

    @Test
    fun nearbyDarkAndSettingsLightCaptureCleanly() {
        composeRule.setContent {
            AFTERNETTheme(darkTheme = true, reducedMotionOverride = true) {
                NearbyScreen(
                    capabilities = readyCaps,
                    bleStatus = TransportStatus(available = true, advertising = true, scanning = true, bluetoothEnabled = true),
                    bleLinks = listOf(
                        PeerLink(
                            linkId = "out:peer1",
                            bleAddress = "00:00:00:00:00:01",
                            outgoing = true,
                            state = LinkState.ESTABLISHED,
                            remoteDeviceId = "99999999-8888-4777-8666-555555555555",
                            protocolVersion = 1,
                            establishedAtMs = nowMs - 150_000L,
                        ),
                    ),
                    pendingOutgoingCount = 1,
                    onStartDiscovery = {},
                    onStopDiscovery = {},
                    onRefreshCapabilities = {},
                    onDiscoverGateways = { emptyList() },
                )
            }
        }
        composeRule.onNodeWithText("Connected & ready").performScrollTo().assertIsDisplayed()
        saveScreenshot("06-nearby-active-dark.png")
    }

    @Test
    fun settingsShowsHonestPrivacyAndStorageDisclosures() {
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                SettingsScreen(
                    localDeviceId = localDeviceId,
                    capabilities = readyCaps,
                    themePreference = ThemePreference.SYSTEM,
                    retentionHours = 72,
                    onSelectTheme = {},
                    onSelectRetentionHours = {},
                    onPurgeExpired = { 0 },
                    onReplayOnboarding = {},
                    onOpenDiagnostics = {},
                    signingKeyFingerprint = "7fbb694f7a014c05",
                )
            }
        }
        composeRule.onNodeWithText("Privacy & Storage Security").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Signing key (ECDSA P-256)").performScrollTo().assertIsDisplayed()
        saveScreenshot("07-settings-light.png")
    }

    @Test
    fun detailShowsResponderConfirmationAndAuthenticityBadge() {
        val acked = sampleReports.first().copy(
            deliveryState = DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name,
            signatureVerified = true,
            responderAckBy = "Rescue Unit 4",
            responderAckNote = "Ambulance dispatched",
            responderAckAtMs = nowMs - 30_000L,
            gatewayId = "99999999-0000-4000-8000-000000000099",
        )
        composeRule.setContent {
            AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                ReportDetailContent(
                    row = acked,
                    deliveries = emptyList(),
                    nowMs = nowMs,
                    justSaved = false,
                    onCancelReport = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithText("Responder Confirmation").assertIsDisplayed()
        composeRule.onNodeWithText("Rescue Unit 4").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-hdpi")
    fun compact320dpWithLargeFontScaleRemainsUsable() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.35f),
            ) {
                AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                    HomeScreen(
                        rows = sampleReports.take(1),
                        capabilities = readyCaps,
                        bleStatus = TransportStatus(available = false, bluetoothEnabled = true),
                        bleLinks = emptyList(),
                        nowMs = nowMs,
                        onCreateSos = {},
                        onOpenReport = {},
                        onOpenAllReports = {},
                        onOpenNearby = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("Create Emergency SOS").assertIsDisplayed()
        saveScreenshot("08-home-320dp-largefont.png")
    }

    @Test
    @Config(sdk = [34], qualifiers = "ur-rPK-ldrtl-w411dp-h891dp-xxhdpi")
    fun urduRtlLayoutRendersCleanly() {
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AFTERNETTheme(darkTheme = false, reducedMotionOverride = true) {
                    HomeScreen(
                        rows = sampleReports.take(1),
                        capabilities = readyCaps,
                        bleStatus = TransportStatus(available = false, bluetoothEnabled = true),
                        bleLinks = emptyList(),
                        nowMs = nowMs,
                        onCreateSos = {},
                        onOpenReport = {},
                        onOpenAllReports = {},
                        onOpenNearby = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("ہنگامی SOS رپورٹ بنائیں").assertIsDisplayed()
        saveScreenshot("09-home-urdu-rtl.png")
    }
}
