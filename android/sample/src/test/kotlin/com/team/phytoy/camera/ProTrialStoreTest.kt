package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ProTrialStoreTest {
    private class MemoryStorage : ProTrialStore.Storage {
        private val values = mutableMapOf<String, Int>()
        override fun getInt(key: String, defaultValue: Int): Int = values[key] ?: defaultValue
        override fun putInt(key: String, value: Int) {
            values[key] = value
        }
    }

    @Test
    fun freshInstallReceivesFullTrialQuotas() {
        val store = ProTrialStore(MemoryStorage())
        assertEquals(ProTrialStore.PHOTO_LIMIT, store.remainingPhotos())
        assertEquals(ProTrialStore.VIDEO_LIMIT, store.remainingVideos())
    }

    @Test
    fun consumingTrialsDecrementsAndFloorsAtZero() {
        val storage = MemoryStorage()
        val store = ProTrialStore(storage)

        assertEquals(2, store.consume(Trial.PHOTO))
        assertEquals(1, store.consume(Trial.PHOTO))
        assertEquals(0, store.consume(Trial.PHOTO))
        assertEquals(0, store.consume(Trial.PHOTO))


        assertEquals(1, store.consume(Trial.VIDEO))
        assertEquals(0, store.consume(Trial.VIDEO))
        assertEquals(0, store.consume(Trial.VIDEO))

        // Persisted counts survive re-instantiation
        val reopened = ProTrialStore(storage)
        assertEquals(0, reopened.remainingPhotos())
        assertEquals(0, reopened.remainingVideos())
    }

    @Test
    fun tieringRebalanceKeepsFourFreeAndFiveStoreSkus() {
        assertEquals(
            setOf(
                CameraStyle.HARINEZUMI_2PP,
                CameraStyle.HARINEZUMI_2PP_MONO,
                CameraStyle.AGFA_505,
                CameraStyle.PIENI_8,
            ),
            StyleProducts.freeStyles,
        )
        assertFalse(CameraStyle.CCD_2003 in StyleProducts.freeStyles)
        assertFalse(CameraStyle.CLASSIC_NC in StyleProducts.freeStyles)
        assertEquals(5, StyleProducts.allProductIds.size)
        // High-conversion interleaved tray: Free, Pro, Pro, Free, Pro...
        assertEquals(CameraStyle.HARINEZUMI_2PP, CameraStyle.entries[0])
        assertEquals(CameraStyle.CCD_2003, CameraStyle.entries[1])
        assertEquals(CameraStyle.CLASSIC_NC, CameraStyle.entries[2])
        assertEquals(CameraStyle.HARINEZUMI_2PP_MONO, CameraStyle.entries[3])
    }

    @Test
    fun silentContinuousShootingIsDefaultAndFourLanguagesResolve() {
        val snapshot = SettingsSnapshot()
        assertFalse(snapshot.reviewAfterCapture)
        val previous = java.util.Locale.getDefault()
        try {
            listOf(
                java.util.Locale.SIMPLIFIED_CHINESE,
                java.util.Locale.KOREA,
                java.util.Locale.JAPAN,
                java.util.Locale.US,
            ).forEach { locale ->
                java.util.Locale.setDefault(locale)
                assertFalse(ToviStrings.galleryVideosTab().isBlank())
            }
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun concurrentTrialConsumptionIsThreadSafeAndExact() {
        val storage = MemoryStorage()
        val threads = 16
        val ready = CountDownLatch(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val cameraResults = Collections.synchronizedList(mutableListOf<Int>())
        val videoResults = Collections.synchronizedList(mutableListOf<Int>())

        repeat(threads) {
            Thread {
                // Separate instances sharing the same backing storage verify the global lock.
                val store = ProTrialStore(storage)
                ready.countDown()
                start.await(5, TimeUnit.SECONDS)
                cameraResults.add(store.consume(Trial.PHOTO))
                videoResults.add(store.consume(Trial.VIDEO))
                done.countDown()
            }.start()
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))

        assertEquals(listOf(2, 1) + List(threads - 2) { 0 }, cameraResults.sortedDescending())
        assertEquals(listOf(1) + List(threads - 1) { 0 }, videoResults.sortedDescending())

        val reopened = ProTrialStore(storage)
        assertEquals(0, reopened.remainingPhotos())
        assertEquals(0, reopened.remainingVideos())
    }

    @Test
    fun brandWordmarkRespectsChannel() {
        assertEquals("TOVI", RetroFinishingRenderer.resolveBrandWordmark("ToviCam"))
        assertEquals("POMI", RetroFinishingRenderer.resolveBrandWordmark("Pomi Camera"))
        assertEquals("POMI", RetroFinishingRenderer.resolveBrandWordmark("PomiCamera"))
        assertEquals("FILM", RetroFinishingRenderer.resolveBrandWordmark("   "))

        val expected = if (BuildConfig.HAS_IN_APP_PURCHASES) "TOVI" else "POMI"
        assertEquals(expected, RetroFinishingRenderer.resolveBrandWordmark())
    }

    @Test
    fun savingsRequireFourPurchasableSinglesAndComparableStorePrices() {
        val all = StyleProducts.ALL_CAMERAS_PRODUCT_ID
        val first = StyleProducts.productIds.values.first()
        val prices = StyleProducts.emptyProducts().mapValues { (id, product) ->
            product.copy(eligible = true, currencyCode = "USD",
                formattedPrice = if (id == all) "19.99" else "5.99",
                priceAmountMicros = if (id == all) 19_990_000L else 5_990_000L)
        }
        val ready = BillingSnapshot(BillingConnection.READY, products = prices, verificationConfigured = true)
        assertEquals(16, ready.bundleSavingsPercent())
        assertEquals(null, ready.copy(ownedProductIds = setOf(first)).bundleSavingsPercent())
        assertEquals(null, ready.copy(pendingProductIds = setOf(first)).bundleSavingsPercent())
        assertEquals(null, ready.copy(products = prices - first).bundleSavingsPercent())
        assertEquals(null, ready.copy(verificationConfigured = false).bundleSavingsPercent())
        val item = prices.getValue(first)
        for (invalid in listOf(item.copy(currencyCode = "EUR"), item.copy(priceAmountMicros = null),
            item.copy(formattedPrice = null), item.copy(priceAmountMicros = 0), item.copy(eligible = false))) {
            assertEquals(null, ready.copy(products = prices + (first to invalid)).bundleSavingsPercent())
        }
    }

    @Test
    fun upgradePreservesLargerLegacyBalanceAndChargesOnlyOnePool() {
        val storage = MemoryStorage()
        storage.putInt("pro_camera_used", 3)
        storage.putInt("pro_darkroom_used", 1)
        storage.putInt("pro_video_import_used", 1)
        val store = ProTrialStore(storage)
        assertEquals(2, store.remainingPhotos())
        assertEquals(-1, store.consume(Trial.NONE))
        assertEquals(1, store.consume(Trial.PHOTO))
        assertEquals(1, ProTrialStore(storage).remainingPhotos())
        assertEquals(1, store.remainingVideos())
    }

    @Test
    fun accessMatrixIncludesFreeCaptureAndIndependentVideoTrials() {
        val flags = listOf(true, false)
        for (pro in flags) for (owned in flags) for (fx in flags) for (video in flags)
            for (convert in flags) for (photos in 0..3) for (videos in 0..2) {
                val result = ExportAccess.resolve(pro, owned, fx, video, convert, photos, videos)
                val free = pro || (owned && !fx && !convert)
                val expected = if (free) Trial.NONE else if (video || convert) Trial.VIDEO else Trial.PHOTO
                assertEquals(expected, result.trial)
                assertEquals(!free && (if (video || convert) videos else photos) == 0, result.blocker != null)
                if (result.blocker != null) {
                    val reason = when {
                        convert -> PurchaseSource.VIDEO
                        owned -> PurchaseSource.DARKROOM
                        video -> PurchaseSource.RECORDING
                        else -> PurchaseSource.CAMERA
                    }
                    assertEquals(reason, result.blocker)
                }
            }
    }
}
