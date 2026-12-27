package com.team.phytoy.camera

import android.app.Activity
import android.app.Dialog

/** Product and privacy information is available offline, without a web tracker. */
internal object ProductInfo {
    private var dialog: Dialog? = null

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    fun showAbout(activity: Activity) {
        @Suppress("DEPRECATION")
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
        showAbout(activity, version)
    }

    private fun showAbout(activity: Activity, version: String) {
        dismiss()
        val body = listOf(
            if (BuildConfig.HAS_IN_APP_PURCHASES) activity.getString(
                R.string.catalog_info,
                CameraStyle.entries.size, StyleProducts.freeStyles.size,
                CameraStyle.entries.size - StyleProducts.freeStyles.size, StyleProducts.productIds.size,
                ProTrialStore.PHOTO_LIMIT, ProTrialStore.VIDEO_LIMIT,
            ) else "",
            activity.getString(R.string.product_info_body),
            SupportInfo.contactText(activity),
        ).filter(String::isNotBlank).joinToString("\n\n")
        dialog = ToviBottomSheet.showDialog(activity) { sheet, host ->
            sheet.showInfo(
                title = activity.getString(R.string.product_info_title, version),
                body = body,
                primaryLabel = activity.getString(R.string.product_info_close),
                onPrimary = { host.dismiss() },
                secondaryLabel = if (SupportInfo.hasEmail) activity.getString(R.string.support_title) else null,
                onSecondary = if (SupportInfo.hasEmail) {
                    { host.dismiss(); SupportInfo.email(activity) }
                } else null,
            )
        }
    }

    fun showPrivacy(activity: Activity) {
        dismiss()
        val body = listOf(
            activity.getString(
                R.string.privacy_channel_body,
                activity.getString(R.string.billing_store_name),
                activity.getString(R.string.billing_account_name),
            ),
            activity.getString(R.string.media_privacy),
            if (BuildConfig.HAS_IN_APP_PURCHASES) activity.getString(R.string.trial_privacy) else "",
            SupportInfo.contactText(activity),
        ).filter(String::isNotBlank).joinToString("\n\n")
        dialog = ToviBottomSheet.showDialog(activity) { sheet, host ->
            sheet.showInfo(
                title = activity.getString(R.string.product_privacy_title),
                body = body,
                primaryLabel = activity.getString(R.string.product_info_close),
                onPrimary = { host.dismiss() },
                secondaryLabel = if (SupportInfo.hasPolicyUrl) activity.getString(R.string.support_online_policy) else null,
                onSecondary = if (SupportInfo.hasPolicyUrl) {
                    { host.dismiss(); SupportInfo.openPolicy(activity) }
                } else null,
            )
        }
    }

    fun showLicenses(activity: Activity) {
        dismiss()
        val notices = listOf(R.raw.open_source_notices, R.raw.channel_billing_notices).joinToString("\n\n") { resource ->
            activity.resources.openRawResource(resource).bufferedReader().use { it.readText() }
        }
        dialog = ToviBottomSheet.showDialog(activity) { sheet, host ->
            sheet.showInfo(
                title = activity.getString(R.string.product_licenses_title),
                body = notices,
                selectable = true,
                textSizeSp = 12f,
                primaryLabel = activity.getString(R.string.product_info_close),
                onPrimary = { host.dismiss() },
            )
        }
    }
}
