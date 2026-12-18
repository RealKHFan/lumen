package io.github.realkhfan.lumen.screens

import android.content.pm.PackageManager
import android.net.Uri
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContextImpl

/**
 * Robolectric says Lumen may change every photo; a real phone says no for photos other apps
 * (like the camera) saved. This makes the test phone answer like the real one.
 */
@Implements(className = ShadowContextImpl.CLASS_NAME, isInAndroidSdk = false)
class NoWriteAccess : ShadowContextImpl() {
    @Implementation
    protected fun checkUriPermission(uri: Uri, pid: Int, uid: Int, modeFlags: Int): Int = PackageManager.PERMISSION_DENIED
}
