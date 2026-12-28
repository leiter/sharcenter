package cut.the.crap.platform

import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene

/**
 * The view controller currently on top of the presentation stack, used to present modal UIKit
 * controllers (share sheet, document picker) from otherwise-Compose code.
 *
 * Starts from the **highest visible window**, not `keyWindow`. Compose Multiplatform shows dialogs
 * in a window of its own above the app (`ComposeLayersViewController`, alert level + 1), shown while
 * a dialog is open and hidden when the last one closes. So:
 * - with a dialog open, the picker must be presented from that window, or it would appear *under*
 *   the dialog;
 * - with none open, that window is hidden and must be skipped — presenting from it (as `keyWindow`
 *   could still report it) made the picker vanish with it (iOS build 4: "Choose file" did nothing).
 * Callers that close a dialog and open a picker in the same tap must therefore wait until the
 * dialog is gone (see `IdentityScreen`), so this finds the app window rather than the closing one.
 */
internal fun topViewController(): UIViewController? {
    var controller = topVisibleWindow()?.rootViewController
        ?: UIApplication.sharedApplication.keyWindow?.rootViewController
    while (controller?.presentedViewController != null) {
        controller = controller.presentedViewController
    }
    return controller
}

private fun topVisibleWindow(): UIWindow? =
    UIApplication.sharedApplication.connectedScenes
        .filterIsInstance<UIWindowScene>()
        .flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }
        .filter { !it.hidden && it.rootViewController != null }
        .maxByOrNull { it.windowLevel }
