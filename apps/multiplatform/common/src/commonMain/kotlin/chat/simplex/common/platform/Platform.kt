package chat.simplex.common.platform

import androidx.compose.animation.core.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import chat.simplex.common.model.ChatId
import chat.simplex.common.model.NotificationsMode
import chat.simplex.common.ui.theme.CurrentColors
import chat.simplex.common.views.badges.BadgeProduct
import chat.simplex.common.views.badges.BadgePurchaseOutcome
import chat.simplex.common.views.badges.BadgeStoreError
import chat.simplex.common.views.badges.BadgeStoreProductId
import chat.simplex.common.views.badges.BadgeStoreReceipt
import kotlinx.coroutines.Job
import java.io.Closeable

interface PlatformInterface {
  suspend fun androidServiceStart() {}
  fun androidServiceSafeStop() {}
  fun androidCallServiceSafeStop() {}
  fun androidNotificationsModeChanged(mode: NotificationsMode) {}
  fun androidChatStartedAfterBeingOff() {}
  fun androidChatStopped() {}
  fun androidChatInitializedAndStarted() {}
  fun androidIsBackgroundCallAllowed(): Boolean = true
  fun androidSetNightModeIfSupported() {}
  fun androidSetStatusAndNavigationBarAppearance(isLightStatusBar: Boolean, isLightNavBar: Boolean, blackNavBar: Boolean = false, themeBackgroundColor: Color = CurrentColors.value.colors.background) {}
  fun androidStartCallActivity(acceptCall: Boolean, remoteHostId: Long? = null, chatId: ChatId? = null) {}
  fun androidPictureInPictureAllowed(): Boolean = true
  fun androidCallEnded() {}
  fun androidRestartNetworkObserver() {}
  fun androidCreateActiveCallState(): Closeable = Closeable { }
  fun androidIsXiaomiDevice(): Boolean = false
  // Requests the Google Play account country into [androidPlayStoreCountry]
  fun androidLoadPlayStoreCountry() {}
  // Play Billing, only implemented in the google flavor
  // TODO [badges] desktop and foss pay via Stripe/crypto - these defaults leave them without any
  // product until that path is implemented
  val androidHasPlatformStore: Boolean get() = false
  suspend fun androidLoadBadgeProducts(oneTimeIds: List<BadgeStoreProductId>, subscriptionIds: List<BadgeStoreProductId>): List<BadgeProduct> {
    Log.w(TAG, "androidLoadBadgeProducts: no store on this platform")
    return emptyList()
  }
  suspend fun androidPurchaseBadge(id: BadgeStoreProductId, invoiceId: String): BadgePurchaseOutcome = throw BadgeStoreError.StoreUnavailable
  suspend fun androidAcknowledgeBadgePurchase(receipt: BadgeStoreReceipt) {}
  suspend fun androidFinishBadgePurchase(receipt: BadgeStoreReceipt) {}
  suspend fun androidUnfinishedBadgePurchases(): List<BadgePurchaseOutcome> = emptyList()
  fun androidManageBadgeSubscription(productId: String) {}
  val androidApiLevel: Int? get() = null
  // The build distributed via Google Play, which has to follow its policies
  val androidIsPlayStoreBuild: Boolean get() = false
  @Composable fun androidLockPortraitOrientation() {}
  suspend fun androidAskToAllowBackgroundCalls(): Boolean = true
  // Têkilî: what still keeps messages from arriving in the background (null = everything allowed)
  fun androidTekiliBackgroundProblem(): TekiliBackgroundProblem? = null
  // Têkilî: opens the system question or settings page that solves [problem]
  fun androidTekiliFixBackground(problem: TekiliBackgroundProblem) {}
  // Têkilî setup screen "messages in the background": the two checks that must pass and the phone maker's own block
  fun androidTekiliNotificationsAllowed(): Boolean = true
  fun androidTekiliBackgroundAllowed(): Boolean = true
  fun androidTekiliBackgroundRestricted(): Boolean = false
  fun androidTekiliVendor(): TekiliVendor? = null
  // opens the maker's own page for background apps; false when there is no safe way and the app settings opened instead
  fun androidTekiliOpenVendorSettings(): Boolean = false
  @Composable fun desktopShowAppUpdateNotice() {}
}

/** Têkilî: phone makers with their own block for background apps (beyond Android's battery optimization). */
enum class TekiliVendor(val label: String) { XIAOMI("Xiaomi"), HUAWEI("Huawei"), OPPO("Oppo"), VIVO("Vivo"), SAMSUNG("Samsung") }
/** Têkilî: reasons why messages can arrive late (Android only). */
enum class TekiliBackgroundProblem { NOTIFICATIONS_OFF, RESTRICTED, BATTERY }

/**
 * Multiplatform project has separate directories per platform + common directory that contains directories per platform + common for all of them.
 * This means that we can not call code from `android` directory via code from `common/androidMain` directory. So this is a way to do it:
 * - we specify interface that should be implemented by platforms
 * - platforms made its implementation by assigning it to this variable at runtime
 * - common code calls this variable and everything works as expected.
 *
 * Functions that expected to be used on only one platform, should be prefixed with platform name, like androidSomething. It helps
 * to identify it's use-case. Easy to understand that it is only needed on one specific platform. Functions without prefixes are used on
 * more than one platform.
 *
 * See [SimplexApp] and [AppCommon.desktop] for re-assigning of this var
 * */
var platform: PlatformInterface = object : PlatformInterface {}
